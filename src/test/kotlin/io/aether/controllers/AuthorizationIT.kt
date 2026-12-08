package io.aether.controllers

import io.aether.AetherIT
import io.aether.EDITORS
import io.aether.READERS
import io.aether.api.dto.FeatureCreateDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.feature.FeatureService
import io.aether.domain.featureCreate
import io.aether.domain.uniqueName
import io.aether.infra.oidc.OidcProps
import io.ktor.client.request.cookie
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.auth.oidc.OpenIdTestKeys
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin
import tools.jackson.databind.json.JsonMapper
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalKtorApi::class)
class AuthorizationIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()
    private val jsonMapper: JsonMapper = application.koin().get()
    private val oidcProps: OidcProps = application.koin().get()

    @Test
    fun `should return 401 problem detail without access token`() {
        runTest {
            // when calling the admin API without signing in
            val response = anonymousHttpClient.get("/api/admin/features")

            // then it is rejected with a Bearer challenge
            assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
            assertThat(response.headers[HttpHeaders.WWWAuthenticate]).startsWith("Bearer")
            assertThat(jsonMapper.readTree(response.bodyAsText())).isEqualTo(
                jsonMapper.readTree(
                    """
                    {
                      "type": "UNAUTHORIZED",
                      "title": "Unauthorized",
                      "status": 401,
                      "detail": "Authentication is required to access this resource",
                      "instance": "/api/admin/features"
                    }
                    """
                )
            )
        }
    }

    @Test
    fun `should return 401 for expired access token`() {
        runTest {
            // given an admin token that expired ten minutes ago
            val expiredToken = openIdTestKeys.accessToken {
                subject = "test-user"
                issuedAt = Clock.System.now().minus(70.minutes)
                expiresAt = Clock.System.now().minus(10.minutes)
                claim("cognito:groups", listOf("admins"))
            }

            // when calling the admin API with it
            val response = anonymousHttpClient.get("/api/admin/features") {
                cookie("access_token", expiredToken)
            }

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }

    @Test
    fun `should return 401 for access token signed with foreign key`() {
        runTest {
            // given an admin token with the right issuer and audience but signed by another key
            val foreignKeys = OpenIdTestKeys.rsa(issuer = oidcProps.issuer, audience = oidcProps.audience.first())
            val foreignToken = foreignKeys.accessToken {
                subject = "test-user"
                claim("cognito:groups", listOf("admins"))
            }

            // when calling the admin API with it
            val response = anonymousHttpClient.get("/api/admin/features") {
                cookie("access_token", foreignToken)
            }

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }

    @Test
    fun `should return 403 for token without groups`() {
        runTest {
            // when a signed-in user outside every group lists toggles
            val response = anonymousHttpClient.get("/api/admin/features") {
                cookie("access_token", accessToken())
            }

            // then it is forbidden
            assertThat(response.status).isEqualTo(HttpStatusCode.Forbidden)
        }
    }

    @Test
    fun `should allow readers to list toggles but not to create them`() {
        runTest {
            // when a reader lists toggles and tries to create one
            val listResponse = anonymousHttpClient.get("/api/admin/features") {
                cookie("access_token", accessToken(READERS))
            }
            val createResponse = anonymousHttpClient.post("/api/admin/features") {
                cookie("access_token", accessToken(READERS))
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = uniqueName("readers.denied")))
            }

            // then listing works and creating is denied with the missing permission
            assertThat(listResponse.status).isEqualTo(HttpStatusCode.OK)
            assertThat(createResponse.status).isEqualTo(HttpStatusCode.Forbidden)
            assertThat(jsonMapper.readTree(createResponse.bodyAsText())).isEqualTo(
                jsonMapper.readTree(
                    """
                    {
                      "type": "PERMISSION_DENIED",
                      "title": "Forbidden",
                      "status": 403,
                      "detail": "Permission 'feature:write' denied",
                      "instance": "/api/admin/features",
                      "permission": "feature:write"
                    }
                    """
                )
            )
        }
    }

    @Test
    fun `should allow editors to switch toggles but not to see API tokens`() {
        runTest {
            // given a toggle
            val feature = featureService.create(featureCreate(), TEST_ACTOR)

            // when an editor switches it on and lists API tokens
            val switchResponse = anonymousHttpClient.post("/api/admin/features/${feature.name}/environments/development/on") {
                cookie("access_token", accessToken(EDITORS))
            }
            val tokensResponse = anonymousHttpClient.get("/api/admin/api-tokens") {
                cookie("access_token", accessToken(EDITORS))
            }

            // then the switch works and tokens, which hold secrets, are denied
            assertThat(switchResponse.status).isEqualTo(HttpStatusCode.OK)
            assertThat(featureService.find(feature.name).environments.first { it.environment == "development" }.enabled).isTrue()
            assertThat(tokensResponse.status).isEqualTo(HttpStatusCode.Forbidden)
        }
    }
}
