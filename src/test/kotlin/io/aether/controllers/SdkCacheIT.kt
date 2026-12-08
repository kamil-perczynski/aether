package io.aether.controllers

import io.aether.AetherIT
import io.aether.EDITORS
import io.aether.api.dto.AuditPageDto
import io.aether.api.dto.ClientFeaturesDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.apiTokenCreate
import io.aether.domain.feature.FeatureService
import io.aether.domain.featureCreate
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.aether.domain.uniqueName
import io.ktor.client.call.body
import io.ktor.client.request.cookie
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.micrometer.core.instrument.MeterRegistry
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin

class SdkCacheIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()
    private val apiTokenService: ApiTokenService = application.koin().get()
    private val meterRegistry: MeterRegistry = application.koin().get()

    @Test
    fun `should answer unchanged polls without loading toggles or tokens again`() {
        runTest {
            // given a toggle and an SDK that has polled once
            featureService.create(featureCreate(), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            val etag = poll(token.secret).headers[HttpHeaders.ETag]
            val snapshotMisses = misses("aether.feature.snapshot")
            val tokenMisses = misses("aether.api.token")
            val tokenHits = hits("aether.api.token")

            // when it polls five more times with that ETag
            val responses = List(5) { poll(token.secret, etag) }

            // then all are 304, and neither the snapshot nor the token was loaded again
            assertThat(responses.map { it.status }).containsOnly(HttpStatusCode.NotModified)
            assertThat(misses("aether.feature.snapshot")).isEqualTo(snapshotMisses)
            assertThat(misses("aether.api.token")).isEqualTo(tokenMisses)
            assertThat(hits("aether.api.token")).isEqualTo(tokenHits + 5)
        }
    }

    @Test
    fun `should show a change on the very next poll`() {
        runTest {
            // given a toggle and an SDK that has polled
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            val first = poll(token.secret)
            val etag = first.headers[HttpHeaders.ETag]
            assertThat(first.body<ClientFeaturesDto>().features.map { it.name }).contains(feature.name)

            // when the toggle is turned on, then archived
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            val afterSwitch = poll(token.secret, etag)
            httpClient.delete("/api/admin/features/${feature.name}")
            val afterArchive = poll(token.secret, afterSwitch.headers[HttpHeaders.ETag])

            // then each change arrives on the next poll with a new ETag
            assertThat(afterSwitch.status).isEqualTo(HttpStatusCode.OK)
            assertThat(afterSwitch.body<ClientFeaturesDto>().features.single { it.name == feature.name }.enabled).isTrue()
            assertThat(afterArchive.status).isEqualTo(HttpStatusCode.OK)
            assertThat(afterArchive.body<ClientFeaturesDto>().features.map { it.name }).doesNotContain(feature.name)
        }
    }

    @Test
    fun `should reject a revoked token at once although lookups are cached`() {
        runTest {
            // given a client token that has been used, so its lookup is cached
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            assertThat(poll(token.secret).status).isEqualTo(HttpStatusCode.OK)

            // when it is revoked
            httpClient.delete("/api/admin/api-tokens/${token.id}")

            // then the next request is unauthorized
            assertThat(poll(token.secret).status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }

    @Test
    fun `should remember unknown secrets`() {
        runTest {
            // given a secret that was never issued
            val secret = "*:development.${uniqueName("unknown")}"
            val tokenMisses = misses("aether.api.token")

            // when a misconfigured SDK keeps sending it
            val responses = List(3) { poll(secret) }

            // then all are rejected, after looking it up only once
            assertThat(responses.map { it.status }).containsOnly(HttpStatusCode.Unauthorized)
            assertThat(misses("aether.api.token")).isEqualTo(tokenMisses + 1)
        }
    }

    @Test
    fun `should reload everything after an admin clears the caches`() {
        runTest {
            // given an SDK that has polled, so the snapshot and its token are cached
            featureService.create(featureCreate(), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            val etag = poll(token.secret).headers[HttpHeaders.ETag]
            val snapshotMisses = misses("aether.feature.snapshot")
            val tokenMisses = misses("aether.api.token")

            // when an admin clears the caches and the SDK polls again
            val cleared = httpClient.post("/api/admin/caches/clear")
            val next = poll(token.secret, etag)

            // then both were loaded again, nothing changed for the SDK, and the clearing is audited
            assertThat(cleared.status).isEqualTo(HttpStatusCode.NoContent)
            assertThat(next.status).isEqualTo(HttpStatusCode.NotModified)
            assertThat(misses("aether.feature.snapshot")).isEqualTo(snapshotMisses + 1)
            assertThat(misses("aether.api.token")).isEqualTo(tokenMisses + 1)
            val event = httpClient.get("/api/admin/audit?targetType=SYSTEM&limit=1").body<AuditPageDto>().events.single()
            assertThat(event.action).isEqualTo("CACHES_CLEARED")
            assertThat(event.actorName).isEqualTo("admin")
        }
    }

    @Test
    fun `should need cache clear`() {
        runTest {
            // when an editor tries to clear the caches
            val response = anonymousHttpClient.post("/api/admin/caches/clear") { cookie("access_token", accessToken(EDITORS)) }

            // then it is forbidden
            assertThat(response.status).isEqualTo(HttpStatusCode.Forbidden)
        }
    }

    private suspend fun poll(secret: String, etag: String? = null): HttpResponse {
        return anonymousHttpClient.get("/api/client/features") {
            header(HttpHeaders.Authorization, secret)
            if (etag != null) {
                header(HttpHeaders.IfNoneMatch, etag)
            }
        }
    }

    private fun misses(cache: String): Double {
        return gets(cache, "miss")
    }

    private fun hits(cache: String): Double {
        return gets(cache, "hit")
    }

    private fun gets(cache: String, result: String): Double {
        return meterRegistry.find("cache.gets").tag("cache", cache).tag("result", result).functionCounter()!!.count()
    }
}
