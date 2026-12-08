package io.aether.controllers

import io.aether.AetherIT
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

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
    fun `should clear the access token and log out of the identity provider on sign-out`() {
        runTest {
            // when a signed-in user signs out
            val response = httpClient.get("/auth/sign-out")

            // then the cookie is expired and the browser goes to the hosted UI logout
            assertThat(response.status).isEqualTo(HttpStatusCode.Found)
            assertThat(response.headers[HttpHeaders.Location]).isEqualTo(
                "https://idp.test/logout?client_id=2srdne4f5vdutrcbuo7p7iucr5" +
                    "&logout_uri=http%3A%2F%2Flocalhost%3A8080%2Foidc%2Fcognito%2Flogout"
            )
            val cookie = response.headers.getAll(HttpHeaders.SetCookie)!!.single { it.startsWith("access_token=") }
            assertThat(cookie).contains("Max-Age=0").contains("HttpOnly")
        }
    }

    @Test
    fun `should send the browser home after the identity provider logout`() {
        runTest {
            // when Cognito redirects back after logout
            val response = anonymousHttpClient.get("/oidc/cognito/logout")

            // then the browser lands on the toggles page
            assertThat(response.status).isEqualTo(HttpStatusCode.Found)
            assertThat(response.headers[HttpHeaders.Location]).isEqualTo("/")
        }
    }
}
