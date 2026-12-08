package io.aether.controllers

import io.aether.AetherIT
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.FeatureListDto
import io.aether.api.dto.FeatureUsageDto
import io.aether.api.dto.UsageCountsDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.apiTokenCreate
import io.aether.domain.feature.FeatureService
import io.aether.domain.featureCreate
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.aether.domain.uniqueName
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin
import java.time.Instant
import java.time.temporal.ChronoUnit

class MetricsIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()
    private val apiTokenService: ApiTokenService = application.koin().get()

    @Test
    fun `should add up SDK metrics per environment, app and variant`() {
        runTest {
            // given a toggle and client tokens for development and production
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val development = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            val production = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "production"), TEST_ACTOR)
            val shop = uniqueName("shop")
            val billing = uniqueName("billing")

            // when two development reports from the shop and one production report from billing arrive
            postMetrics(development.secret, shop, feature.name, yes = 3, no = 1, variants = """{"blue": 2, "red": 1}""")
            postMetrics(development.secret, shop, feature.name, yes = 2, no = 4, variants = """{"blue": 1}""")
            postMetrics(production.secret, billing, feature.name, yes = 7, no = 0, variants = "{}")

            // then usage adds them up per environment, with the variants and the apps
            val usage = httpClient.get("/api/admin/features/${feature.name}/usage").body<FeatureUsageDto>()
            val dev = usage.environments.single { it.environment == "development" }
            val prod = usage.environments.single { it.environment == "production" }
            assertThat(dev.last24h).isEqualTo(UsageCountsDto(yes = 5, no = 5))
            assertThat(dev.last7d).isEqualTo(UsageCountsDto(yes = 5, no = 5))
            assertThat(dev.variants7d).isEqualTo(mapOf("blue" to 3L, "red" to 1L))
            assertThat(prod.last24h).isEqualTo(UsageCountsDto(yes = 7, no = 0))
            assertThat(dev.lastEvaluatedAt).isNotNull()
            assertThat(usage.apps.map { it.appName to it.environment }).containsExactlyInAnyOrder(shop to "development", billing to "production")
            assertThat(usage.lastEvaluatedAt).isNotNull()
        }
    }

    @Test
    fun `should show when toggles were last evaluated`() {
        runTest {
            // given an evaluated toggle and one never reported
            val evaluated = featureService.create(featureCreate(), TEST_ACTOR)
            val silent = featureService.create(featureCreate(), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            postMetrics(token.secret, uniqueName("app"), evaluated.name, yes = 1, no = 0, variants = "{}")

            // when listing toggles and getting each
            val list = httpClient.get("/api/admin/features").body<FeatureListDto>().features.associateBy { it.name }
            val single = httpClient.get("/api/admin/features/${evaluated.name}").body<FeatureDto>()

            // then only the evaluated one has a last evaluation
            assertThat(list.getValue(evaluated.name).lastEvaluatedAt).isNotNull()
            assertThat(list.getValue(silent.name).lastEvaluatedAt).isNull()
            assertThat(single.lastEvaluatedAt).isNotNull()
        }
    }

    @Test
    fun `should drop counts for unknown and archived toggles`() {
        runTest {
            // given an archived toggle and a token
            val archived = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.archive(archived.name, TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when an SDK reports it and a toggle that never existed
            val response = postMetrics(token.secret, uniqueName("app"), archived.name, yes = 5, no = 5, variants = "{}")
            postMetrics(token.secret, uniqueName("app"), uniqueName("never-created"), yes = 5, no = 5, variants = "{}")

            // then the report is accepted, and after restoring the toggle it shows no usage
            assertThat(response.status).isEqualTo(HttpStatusCode.Accepted)
            featureService.restore(archived.name, TEST_ACTOR)
            val usage = httpClient.get("/api/admin/features/${archived.name}/usage").body<FeatureUsageDto>()
            assertThat(usage.environments.map { it.last7d }).containsOnly(UsageCountsDto(yes = 0, no = 0))
            assertThat(usage.apps).isEmpty()
        }
    }

    @Test
    fun `should reject malformed reports and store registrations`() {
        runTest {
            // given a client token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when an SDK registers, and sends metrics without appName and broken JSON
            val register = anonymousHttpClient.post("/api/client/register") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"appName":"shop","instanceId":"pod-1","sdkVersion":"unleash-client-java:12.3.3","strategies":["default"]}""")
            }
            val noApp = anonymousHttpClient.post("/api/client/metrics") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"bucket":{"toggles":{}}}""")
            }
            val broken = anonymousHttpClient.post("/api/client/metrics") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"appName":""")
            }

            // then the registration is accepted and both bad reports are rejected
            assertThat(register.status).isEqualTo(HttpStatusCode.Accepted)
            assertThat(noApp.status).isEqualTo(HttpStatusCode.BadRequest)
            assertThat(broken.status).isEqualTo(HttpStatusCode.BadRequest)
        }
    }

    private suspend fun postMetrics(token: String, app: String, feature: String, yes: Int, no: Int, variants: String): HttpResponse {
        val stop = Instant.now().minus(1, ChronoUnit.MINUTES)
        val start = stop.minus(1, ChronoUnit.MINUTES)
        val response = anonymousHttpClient.post("/api/client/metrics") {
            header(HttpHeaders.Authorization, token)
            contentType(ContentType.Application.Json)
            setBody(
                """
                {"appName": "$app", "instanceId": "$app-1",
                 "bucket": {"start": "$start", "stop": "$stop",
                            "toggles": {"$feature": {"yes": $yes, "no": $no, "variants": $variants}}}}
                """
            )
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.Accepted)
        return response
    }
}
