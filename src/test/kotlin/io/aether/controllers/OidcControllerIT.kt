package io.aether.controllers

import io.aether.AetherIT
import io.aether.EDITORS
import io.aether.api.dto.MeDto
import io.aether.domain.uniqueName
import io.ktor.client.call.body
import io.ktor.client.request.cookie
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.hostWithPort
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode

@OptIn(ExperimentalKtorApi::class)
class OidcControllerIT : AetherIT() {

    @Test
    fun `should redirect login to the authorization endpoint with PKCE and resource`() {
        runTest {
            // when the browser starts a login
            val response = anonymousHttpClient.get("/oidc/cognito/login")

            // then it is sent to the identity provider with the client, PKCE challenge and resource indicator
            assertThat(response.status).isEqualTo(HttpStatusCode.Found)
            val location = Url(response.headers[HttpHeaders.Location]!!)
            assertThat("${location.protocol.name}://${location.host}${location.encodedPath}").isEqualTo("https://idp.test/authorize")
            assertThat(location.parameters["client_id"]).isEqualTo("2srdne4f5vdutrcbuo7p7iucr5")
            assertThat(location.parameters["redirect_uri"]).endsWith("/oidc/cognito/callback")
            assertThat(location.parameters["code_challenge_method"]).isEqualTo("S256")
            assertThat(location.parameters["resource"]).isEqualTo("http://localhost:8080")
            assertThat(location.parameters["scope"]!!.split(" ")).contains("openid")
        }
    }

    @Test
    fun `should build the callback from the forwarded scheme and host behind a proxy`() {
        runTest {
            // when the browser starts a login through a TLS-terminating proxy
            val response = anonymousHttpClient.get("/oidc/cognito/login") {
                header("X-Forwarded-Proto", "https")
                header("X-Forwarded-Host", "aether.example.com")
            }

            // then the identity provider is told to call back to the public https URL
            assertThat(response.status).isEqualTo(HttpStatusCode.Found)
            val location = Url(response.headers[HttpHeaders.Location]!!)
            assertThat(location.parameters["redirect_uri"]).isEqualTo("https://aether.example.com/oidc/cognito/callback")
        }
    }

    @Test
    fun `should mark the access token cookie secure behind an https proxy`() {
        runTest {
            // when a user signs out through a TLS-terminating proxy
            val response = httpClient.get("/auth/sign-out") {
                header("X-Forwarded-Proto", "https")
            }

            // then the cookie keeps the Secure flag the browser saw it with
            val cookie = response.headers.getAll(HttpHeaders.SetCookie)!!.single { it.startsWith("access_token=") }
            assertThat(cookie).contains("Secure")
        }
    }

    @Test
    fun `should redirect sign-in to the login route of the configured identity provider`() {
        runTest {
            // when the login page starts a sign-in
            val response = anonymousHttpClient.get("/auth/sign-in")

            // then the browser goes to the plugin's login route
            assertThat(response.status).isEqualTo(HttpStatusCode.Found)
            assertThat(response.headers[HttpHeaders.Location]).isEqualTo("/oidc/cognito/login")
        }
    }

    @Test
    fun `should clear the tokens and log out of the identity provider on sign-out`() {
        runTest {
            // when a signed-in user signs out
            val response = httpClient.get("/auth/sign-out")

            // then the cookies are expired and the browser goes to the hosted UI logout, coming back to this host
            assertThat(response.status).isEqualTo(HttpStatusCode.Found)
            val location = Url(response.headers[HttpHeaders.Location]!!)
            assertThat("${location.protocol.name}://${location.hostWithPort}${location.encodedPath}").isEqualTo("${fakeIdp.url}/logout")
            assertThat(location.parameters["client_id"]).isEqualTo("2srdne4f5vdutrcbuo7p7iucr5")
            assertThat(location.parameters["logout_uri"]).isEqualTo("$baseUrl/oidc/cognito/logout")
            val cookies = response.headers.getAll(HttpHeaders.SetCookie)!!
            assertThat(cookies.single { it.startsWith("access_token=") }).contains("Max-Age=0").contains("HttpOnly")
            assertThat(cookies.single { it.startsWith("id_token=") })
                .contains("Max-Age=0")
                .contains("HttpOnly")
                .contains("Path=/auth/sign-out")
        }
    }

    @Test
    fun `should send the identity provider back to the public host after logout behind a proxy`() {
        runTest {
            // when a user signs out through a TLS-terminating proxy
            val response = httpClient.get("/auth/sign-out") {
                header("X-Forwarded-Proto", "https")
                header("X-Forwarded-Host", "aether.example.com")
            }

            // then the logout returns to the public https URL
            val location = Url(response.headers[HttpHeaders.Location]!!)
            assertThat(location.parameters["logout_uri"]).isEqualTo("https://aether.example.com/oidc/cognito/logout")
        }
    }

    @Test
    fun `should show the signed-out page after the identity provider logout`() {
        runTest {
            // when Cognito redirects back after logout
            val response = anonymousHttpClient.get("/oidc/cognito/logout")

            // then the browser lands on the sign-in page with a signed-out notice
            assertThat(response.status).isEqualTo(HttpStatusCode.Found)
            assertThat(response.headers[HttpHeaders.Location]).isEqualTo("/login.html?signed-out")
        }
    }

    @Test
    fun `should return the signed-in user with the profile from userinfo`() {
        runTest {
            // given an editor whose profile the identity provider knows
            val subject = uniqueName("user")
            fakeIdp.registerProfile(
                subject,
                """{"sub":"$subject","username":"google_123","preferred_username":"ada","name":"Ada Lovelace","email":"ada@example.com","email_verified":"true"}""",
            )

            // when asking who is signed in
            val response = anonymousHttpClient.get("/api/me") {
                cookie("access_token", accessTokenFor(subject, EDITORS))
            }

            // then the profile comes from userinfo and access from the token's groups
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            assertThat(response.body<MeDto>()).isEqualTo(
                MeDto(
                    id = subject,
                    username = "google_123",
                    preferredUsername = "ada",
                    name = "Ada Lovelace",
                    email = "ada@example.com",
                    groups = listOf("editors"),
                    permissions = listOf("audit:read", "environment:read", "feature:read", "feature:write"),
                )
            )
        }
    }

    @Test
    fun `should reuse userinfo for the same access token`() {
        runTest {
            // given a signed-in user
            val subject = uniqueName("user")
            fakeIdp.registerProfile(subject, """{"sub":"$subject","email":"cache@example.com"}""")
            val accessToken = accessTokenFor(subject, EDITORS)

            // when several pages ask who is signed in
            repeat(3) {
                val response = anonymousHttpClient.get("/api/me") {
                    cookie("access_token", accessToken)
                }
                assertThat(response.body<MeDto>().email).isEqualTo("cache@example.com")
            }

            // then the identity provider is asked once
            assertThat(fakeIdp.userinfoCalls(subject)).isEqualTo(1)
        }
    }

    @Test
    fun `should return 401 when userinfo belongs to another subject`() {
        runTest {
            // given an identity provider answering with someone else's profile
            val subject = uniqueName("user")
            fakeIdp.registerProfile(subject, """{"sub":"${uniqueName("someone-else")}","email":"mallory@example.com"}""")

            // when asking who is signed in
            val response = anonymousHttpClient.get("/api/me") {
                cookie("access_token", accessTokenFor(subject, EDITORS))
            }

            // then the profile is not trusted
            assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }

    @Test
    fun `should return 401 when the identity provider rejects the token`() {
        runTest {
            // given a subject the identity provider does not know, e.g. signed out globally
            val subject = uniqueName("revoked")

            // when asking who is signed in
            val response = anonymousHttpClient.get("/api/me") {
                cookie("access_token", accessTokenFor(subject, EDITORS))
            }

            // then the browser has to sign in again
            assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
            assertThat(response.body<JsonNode>()["type"].asString()).isEqualTo("ACCESS_TOKEN_INVALID")
        }
    }

    @Test
    fun `should return 401 for me when signed out`() {
        runTest {
            // when asking who is signed in without a token
            val response = anonymousHttpClient.get("/api/me")

            // then the browser has to sign in
            assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }
}
