package io.aether.controllers

import io.aether.AetherIT
import io.aether.domain.token.ApiTokenType
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * The payloads asserted here are what Unleash server-side SDKs parse.
 */
class ClientApiControllerIT : AetherIT() {

    @Test
    fun `should return toggles in Unleash client format for token environment`() = runTest {
        // given toggles in different states and a development client token
        val devOnly = createFeature(uniqueName("dev-only"), "development").name
        val prodOnly = createFeature(uniqueName("prod-only"), "production").name
        val token = createToken(ApiTokenType.CLIENT, "development")

        // when an SDK fetches toggles
        val response = httpClient.get("/api/client/features") {
            header(HttpHeaders.Authorization, token)
        }

        // then toggles are evaluated for development with the default strategy
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        val body = json(response)
        assertThat(body["version"].asInt()).isEqualTo(2)
        assertThat(body["query"]["environment"].asString()).isEqualTo("development")
        val features = body["features"].values().associateBy { it["name"].asString() }
        assertThat(features[devOnly]!!["enabled"].asBoolean()).isTrue()
        assertThat(features[prodOnly]!!["enabled"].asBoolean()).isFalse()

        val feature = features.getValue(devOnly)
        assertThat(feature["type"].asString()).isEqualTo("release")
        assertThat(feature["project"].asString()).isEqualTo("default")
        assertThat(feature["stale"].asBoolean()).isFalse()
        assertThat(feature["impressionData"].asBoolean()).isFalse()
        assertThat(feature["variants"].isArray).isTrue()
        assertThat(feature["variants"].size()).isZero()
        assertThat(feature["strategies"].size()).isEqualTo(1)
        assertThat(feature["strategies"][0]["name"].asString()).isEqualTo("default")
        assertThat(feature["strategies"][0]["parameters"].isObject).isTrue()
        assertThat(feature["strategies"][0]["constraints"].isArray).isTrue()
    }

    @Test
    fun `should accept bearer prefixed token`() = runTest {
        // given a client token
        val token = createToken(ApiTokenType.CLIENT, "development")

        // when it is sent with a Bearer prefix
        val response = httpClient.get("/api/client/features") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }

        // then it is accepted
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
    }

    @Test
    fun `should return 304 when toggles did not change and new ETag after a change`() = runTest {
        // given a toggle and the current ETag
        val name = createFeature(uniqueName("dark-mode")).name
        val token = createToken(ApiTokenType.CLIENT, "development")
        val first = httpClient.get("/api/client/features") { header(HttpHeaders.Authorization, token) }
        val etag = first.headers[HttpHeaders.ETag]
        assertThat(etag).isNotBlank()

        // when polling with the same ETag
        val unchanged = httpClient.get("/api/client/features") {
            header(HttpHeaders.Authorization, token)
            header(HttpHeaders.IfNoneMatch, etag)
        }

        // then nothing is sent
        assertThat(unchanged.status).isEqualTo(HttpStatusCode.NotModified)

        // when the toggle is turned on and the SDK polls again
        featureRepo.setEnabled(name, "development", true)
        val changed = httpClient.get("/api/client/features") {
            header(HttpHeaders.Authorization, token)
            header(HttpHeaders.IfNoneMatch, etag)
        }

        // then the new state arrives with a new ETag
        assertThat(changed.status).isEqualTo(HttpStatusCode.OK)
        assertThat(changed.headers[HttpHeaders.ETag]).isNotEqualTo(etag)
        val feature = json(changed)["features"].values().single { it["name"].asString() == name }
        assertThat(feature["enabled"].asBoolean()).isTrue()
    }

    @Test
    fun `should return 401 without a valid client token`() = runTest {
        // given a frontend token
        val frontendToken = createToken(ApiTokenType.FRONTEND, "development")

        // when calling without a token, with an unknown token, and with a frontend token
        val missing = httpClient.get("/api/client/features")
        val unknown = httpClient.get("/api/client/features") {
            header(HttpHeaders.Authorization, "*:development.${uniqueName("unknown")}")
        }
        val wrongType = httpClient.get("/api/client/features") { header(HttpHeaders.Authorization, frontendToken) }

        // then all are rejected
        assertThat(missing.status).isEqualTo(HttpStatusCode.Unauthorized)
        assertThat(unknown.status).isEqualTo(HttpStatusCode.Unauthorized)
        assertThat(wrongType.status).isEqualTo(HttpStatusCode.Unauthorized)
    }

    @Test
    fun `should return single toggle`() = runTest {
        // given a toggle on in production and a production token
        val name = createFeature(uniqueName("dark-mode"), "production").name
        val token = createToken(ApiTokenType.CLIENT, "production")

        // when an SDK fetches it by name, and a toggle that was never created
        val response = httpClient.get("/api/client/features/$name") {
            header(HttpHeaders.Authorization, token)
        }
        val missing = httpClient.get("/api/client/features/${uniqueName("missing")}") {
            header(HttpHeaders.Authorization, token)
        }

        // then it is enabled, and unknown toggles are 404
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        assertThat(json(response)["enabled"].asBoolean()).isTrue()
        assertThat(missing.status).isEqualTo(HttpStatusCode.NotFound)
    }

    @Test
    fun `should accept SDK registration and metrics`() = runTest {
        // given a client token
        val token = createToken(ApiTokenType.CLIENT, "development")

        // when an SDK registers and sends metrics
        val register = httpClient.post("/api/client/register") {
            header(HttpHeaders.Authorization, token)
            contentType(ContentType.Application.Json)
            setBody("""{"appName":"test","instanceId":"1","strategies":["default"],"started":"2026-12-08T00:00:00Z","interval":15000}""")
        }
        val metrics = httpClient.post("/api/client/metrics") {
            header(HttpHeaders.Authorization, token)
            contentType(ContentType.Application.Json)
            setBody("""{"appName":"test","instanceId":"1","bucket":{"start":"2026-12-08T00:00:00Z","stop":"2026-12-08T00:01:00Z","toggles":{}}}""")
        }
        val anonymous = httpClient.post("/api/client/metrics")

        // then both are accepted, anonymous calls are not
        assertThat(register.status).isEqualTo(HttpStatusCode.Accepted)
        assertThat(metrics.status).isEqualTo(HttpStatusCode.Accepted)
        assertThat(anonymous.status).isEqualTo(HttpStatusCode.Unauthorized)
    }
}
