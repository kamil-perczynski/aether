package io.aether.controllers

import io.aether.AetherIT
import io.aether.api.dto.FrontendToggleDto
import io.aether.api.dto.FrontendTogglesDto
import io.aether.api.dto.FrontendVariantDto
import io.aether.domain.apiTokenCreate
import io.aether.domain.feature.FeatureService
import io.aether.domain.featureCreate
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.request.post
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin

class FrontendApiControllerIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()
    private val apiTokenService: ApiTokenService = application.koin().get()

    @Test
    fun `should return only toggles enabled in token environment`() {
        runTest {
            // given toggles in different states and a production frontend token
            val prodOnly = featureService.create(featureCreate())
            featureService.setEnabled(prodOnly.name, "production", true)
            val devOnly = featureService.create(featureCreate())
            featureService.setEnabled(devOnly.name, "development", true)
            val off = featureService.create(featureCreate())
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "production"))
            val own = setOf(prodOnly.name, devOnly.name, off.name)

            // when a frontend SDK fetches toggles with GET and POST
            val get = anonymousHttpClient.get("/api/frontend") { header(HttpHeaders.Authorization, token.secret) }
            val post = anonymousHttpClient.post("/api/frontend") { header(HttpHeaders.Authorization, token.secret) }

            // then of the three only the production toggle is returned, with the disabled variant
            assertThat(get.status).isEqualTo(HttpStatusCode.OK)
            assertThat(get.body<FrontendTogglesDto>().toggles.filter { it.name in own }).containsExactly(
                FrontendToggleDto(
                    name = prodOnly.name,
                    enabled = true,
                    variant = FrontendVariantDto(name = "disabled", enabled = false, featureEnabled = true),
                    impressionData = false,
                )
            )
            assertThat(post.status).isEqualTo(HttpStatusCode.OK)
            assertThat(post.body<FrontendTogglesDto>().toggles.filter { it.name in own }.map { it.name })
                .containsExactly(prodOnly.name)
        }
    }

    @Test
    fun `should return 401 for client token`() {
        runTest {
            // given a client token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "production"))

            // when it is used on the frontend API
            val response = anonymousHttpClient.get("/api/frontend") { header(HttpHeaders.Authorization, token.secret) }

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }

    @Test
    fun `should allow cross-origin calls from browsers`() {
        runTest {
            // given a frontend token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"))

            // when a browser sends a preflight and then the request from another origin
            val preflight = anonymousHttpClient.options("/api/frontend") {
                header(HttpHeaders.Origin, "https://shop.example.com")
                header(HttpHeaders.AccessControlRequestMethod, "GET")
                header(HttpHeaders.AccessControlRequestHeaders, "authorization,unleash-appname")
            }
            val request = anonymousHttpClient.get("/api/frontend") {
                header(HttpHeaders.Origin, "https://shop.example.com")
                header(HttpHeaders.Authorization, token.secret)
            }

            // then both are allowed
            assertThat(preflight.status).isEqualTo(HttpStatusCode.OK)
            assertThat(preflight.headers[HttpHeaders.AccessControlAllowOrigin]).isEqualTo("*")
            assertThat(request.status).isEqualTo(HttpStatusCode.OK)
            assertThat(request.headers[HttpHeaders.AccessControlAllowOrigin]).isEqualTo("*")
        }
    }

    @Test
    fun `should accept frontend SDK registration and metrics`() {
        runTest {
            // given a frontend token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"))

            // when the SDK registers and sends metrics
            val register = anonymousHttpClient.post("/api/frontend/client/register") { header(HttpHeaders.Authorization, token.secret) }
            val metrics = anonymousHttpClient.post("/api/frontend/client/metrics") { header(HttpHeaders.Authorization, token.secret) }

            // then both are accepted
            assertThat(register.status).isEqualTo(HttpStatusCode.Accepted)
            assertThat(metrics.status).isEqualTo(HttpStatusCode.Accepted)
        }
    }
}
