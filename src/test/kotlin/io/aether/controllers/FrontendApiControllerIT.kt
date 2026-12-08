package io.aether.controllers

import io.aether.AetherIT
import io.aether.domain.token.ApiTokenType
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.request.post
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * The payloads asserted here are what Unleash frontend SDKs parse.
 */
class FrontendApiControllerIT : AetherIT() {

    @Test
    fun `should return only toggles enabled in token environment`() = runTest {
        // given toggles in different states and a production frontend token
        val prodOnly = createFeature(uniqueName("prod-only"), "production").name
        val devOnly = createFeature(uniqueName("dev-only"), "development").name
        val off = createFeature(uniqueName("off")).name
        val token = createToken(ApiTokenType.FRONTEND, "production")

        // when a frontend SDK fetches toggles with GET and POST
        val get = httpClient.get("/api/frontend") { header(HttpHeaders.Authorization, token) }
        val post = httpClient.post("/api/frontend") { header(HttpHeaders.Authorization, token) }

        // then of the three only the production toggle is returned, with the disabled variant
        assertThat(get.status).isEqualTo(HttpStatusCode.OK)
        val toggles = json(get)["toggles"].values().filter { it["name"].asString() in setOf(prodOnly, devOnly, off) }
        assertThat(toggles.map { it["name"].asString() }).containsExactly(prodOnly)
        assertThat(toggles[0]["enabled"].asBoolean()).isTrue()
        assertThat(toggles[0]["impressionData"].asBoolean()).isFalse()
        assertThat(toggles[0]["variant"]["name"].asString()).isEqualTo("disabled")
        assertThat(toggles[0]["variant"]["enabled"].asBoolean()).isFalse()
        assertThat(toggles[0]["variant"]["feature_enabled"].asBoolean()).isTrue()

        assertThat(post.status).isEqualTo(HttpStatusCode.OK)
        val postNames = json(post)["toggles"].values().map { it["name"].asString() }
        assertThat(postNames).contains(prodOnly).doesNotContain(devOnly, off)
    }

    @Test
    fun `should return 401 for client token`() = runTest {
        // given a client token
        val token = createToken(ApiTokenType.CLIENT, "production")

        // when it is used on the frontend API
        val response = httpClient.get("/api/frontend") { header(HttpHeaders.Authorization, token) }

        // then it is rejected
        assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
    }

    @Test
    fun `should allow cross-origin calls from browsers`() = runTest {
        // given a frontend token
        val token = createToken(ApiTokenType.FRONTEND, "development")

        // when a browser sends a preflight and then the request from another origin
        val preflight = httpClient.options("/api/frontend") {
            header(HttpHeaders.Origin, "https://shop.example.com")
            header(HttpHeaders.AccessControlRequestMethod, "GET")
            header(HttpHeaders.AccessControlRequestHeaders, "authorization,unleash-appname")
        }
        val request = httpClient.get("/api/frontend") {
            header(HttpHeaders.Origin, "https://shop.example.com")
            header(HttpHeaders.Authorization, token)
        }

        // then both are allowed
        assertThat(preflight.status).isEqualTo(HttpStatusCode.OK)
        assertThat(preflight.headers[HttpHeaders.AccessControlAllowOrigin]).isEqualTo("*")
        assertThat(request.status).isEqualTo(HttpStatusCode.OK)
        assertThat(request.headers[HttpHeaders.AccessControlAllowOrigin]).isEqualTo("*")
    }

    @Test
    fun `should accept frontend SDK registration and metrics`() = runTest {
        // given a frontend token
        val token = createToken(ApiTokenType.FRONTEND, "development")

        // when the SDK registers and sends metrics
        val register = httpClient.post("/api/frontend/client/register") { header(HttpHeaders.Authorization, token) }
        val metrics = httpClient.post("/api/frontend/client/metrics") { header(HttpHeaders.Authorization, token) }

        // then both are accepted
        assertThat(register.status).isEqualTo(HttpStatusCode.Accepted)
        assertThat(metrics.status).isEqualTo(HttpStatusCode.Accepted)
    }
}
