package io.aether.controllers

import io.aether.AetherIT
import io.aether.api.dto.ClientFeatureDto
import io.aether.api.dto.ClientFeaturesDto
import io.aether.api.dto.ClientStrategyDto
import io.aether.api.dto.ConstraintDto
import io.aether.api.dto.VariantDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.apiTokenCreate
import io.aether.domain.constraint
import io.aether.domain.feature.ConstraintOperator
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.StrategyNames
import io.aether.domain.featureCreate
import io.aether.domain.strategyWrite
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.aether.domain.uniqueName
import io.aether.domain.variantWrite
import io.ktor.client.call.body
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
import org.koin.ktor.plugin.koin

class ClientApiControllerIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()
    private val apiTokenService: ApiTokenService = application.koin().get()

    @Test
    fun `should return toggles in Unleash client format for token environment`() {
        runTest {
            // given toggles in different states and a development client token
            val devOnly = featureService.create(featureCreate(description = "Dev only"), TEST_ACTOR)
            featureService.setEnabled(devOnly.name, "development", true, TEST_ACTOR)
            val prodOnly = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(prodOnly.name, "production", true, TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when an SDK fetches toggles
            val response = anonymousHttpClient.get("/api/client/features") {
                header(HttpHeaders.Authorization, token.secret)
            }

            // then toggles are evaluated for development with the default strategy
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val body = response.body<ClientFeaturesDto>()
            assertThat(body.version).isEqualTo(2)
            assertThat(body.query.environment).isEqualTo("development")
            val features = body.features.associateBy { it.name }
            assertThat(features[devOnly.name]).isEqualTo(
                ClientFeatureDto(
                    name = devOnly.name,
                    description = "Dev only",
                    type = "release",
                    enabled = true,
                    stale = false,
                    impressionData = false,
                    project = "default",
                    strategies = listOf(ClientStrategyDto(name = "default", parameters = emptyMap(), constraints = emptyList(), variants = emptyList())),
                    variants = emptyList(),
                )
            )
            assertThat(features[prodOnly.name]!!.enabled).isFalse()
        }
    }

    @Test
    fun `should send strategies, constraints and variants of the token environment`() {
        runTest {
            // given a toggle on in development with a constrained rollout, a disabled strategy and variants
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(
                feature.name,
                "development",
                strategyWrite(
                    StrategyNames.FLEXIBLE_ROLLOUT,
                    parameters = mapOf("rollout" to "40", "stickiness" to "userId"),
                    constraints = listOf(constraint("appName", ConstraintOperator.IN, listOf("shop"), caseInsensitive = true)),
                    variants = listOf(variantWrite("red")),
                ),
                TEST_ACTOR,
            )
            featureService.addStrategy(feature.name, "development", strategyWrite(StrategyNames.DEFAULT, disabled = true), TEST_ACTOR)
            featureService.setVariants(feature.name, "development", listOf(variantWrite("a", weight = 300), variantWrite("b")), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when an SDK fetches the toggle
            val response = anonymousHttpClient.get("/api/client/features/${feature.name}") {
                header(HttpHeaders.Authorization, token.secret)
            }

            // then it gets the active strategy with its constraint and variants, and the toggle variants
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val body = response.body<ClientFeatureDto>()
            assertThat(body.enabled).isTrue()
            assertThat(body.strategies).containsExactly(
                ClientStrategyDto(
                    name = "flexibleRollout",
                    parameters = mapOf("rollout" to "40", "stickiness" to "userId", "groupId" to feature.name),
                    constraints = listOf(
                        ConstraintDto(contextName = "appName", operator = "IN", propertyValues = listOf("shop"), inverted = false, caseInsensitive = true)
                    ),
                    variants = listOf(
                        VariantDto(name = "red", weight = 1000, weightType = "variable", stickiness = "default", overrides = emptyList())
                    ),
                )
            )
            assertThat(body.variants.map { Triple(it.name, it.weight, it.weightType) }).containsExactly(
                Triple("a", 300, "fix"),
                Triple("b", 700, "variable"),
            )
        }
    }

    @Test
    fun `should report a toggle with only disabled strategies as off`() {
        runTest {
            // given a toggle on in development whose only strategy is disabled
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(feature.name, "development", strategyWrite(StrategyNames.DEFAULT, disabled = true), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when an SDK fetches it
            val body = anonymousHttpClient.get("/api/client/features/${feature.name}") {
                header(HttpHeaders.Authorization, token.secret)
            }.body<ClientFeatureDto>()

            // then it is off: nobody can match
            assertThat(body.enabled).isFalse()
            assertThat(body.strategies).isEmpty()
        }
    }

    @Test
    fun `should accept bearer prefixed token`() {
        runTest {
            // given a client token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when it is sent with a Bearer prefix
            val response = anonymousHttpClient.get("/api/client/features") {
                header(HttpHeaders.Authorization, "Bearer ${token.secret}")
            }

            // then it is accepted
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        }
    }

    @Test
    fun `should return 304 when toggles did not change and new ETag after a change`() {
        runTest {
            // given a toggle and the current ETag
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            val first = anonymousHttpClient.get("/api/client/features") { header(HttpHeaders.Authorization, token.secret) }
            val etag = first.headers[HttpHeaders.ETag]
            assertThat(etag).isNotBlank()

            // when polling with the same ETag
            val unchanged = anonymousHttpClient.get("/api/client/features") {
                header(HttpHeaders.Authorization, token.secret)
                header(HttpHeaders.IfNoneMatch, etag)
            }

            // then nothing is sent
            assertThat(unchanged.status).isEqualTo(HttpStatusCode.NotModified)

            // when the toggle is turned on and the SDK polls again
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            val changed = anonymousHttpClient.get("/api/client/features") {
                header(HttpHeaders.Authorization, token.secret)
                header(HttpHeaders.IfNoneMatch, etag)
            }

            // then the new state arrives with a new ETag
            assertThat(changed.status).isEqualTo(HttpStatusCode.OK)
            assertThat(changed.headers[HttpHeaders.ETag]).isNotEqualTo(etag)
            assertThat(changed.body<ClientFeaturesDto>().features.single { it.name == feature.name }.enabled).isTrue()
        }
    }

    @Test
    fun `should return 401 without a valid client token`() {
        runTest {
            // given a frontend token
            val frontendToken = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"), TEST_ACTOR)

            // when calling without a token, with an unknown token, and with a frontend token
            val missing = anonymousHttpClient.get("/api/client/features")
            val unknown = anonymousHttpClient.get("/api/client/features") {
                header(HttpHeaders.Authorization, "*:development.${uniqueName("unknown")}")
            }
            val wrongType = anonymousHttpClient.get("/api/client/features") {
                header(HttpHeaders.Authorization, frontendToken.secret)
            }

            // then all are rejected
            assertThat(missing.status).isEqualTo(HttpStatusCode.Unauthorized)
            assertThat(unknown.status).isEqualTo(HttpStatusCode.Unauthorized)
            assertThat(wrongType.status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }

    @Test
    fun `should return single toggle`() {
        runTest {
            // given a toggle on in production and a production token
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "production", true, TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "production"), TEST_ACTOR)

            // when an SDK fetches it by name, and a toggle that was never created
            val response = anonymousHttpClient.get("/api/client/features/${feature.name}") {
                header(HttpHeaders.Authorization, token.secret)
            }
            val missing = anonymousHttpClient.get("/api/client/features/${uniqueName("missing")}") {
                header(HttpHeaders.Authorization, token.secret)
            }

            // then it is enabled, and unknown toggles are 404
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            assertThat(response.body<ClientFeatureDto>().enabled).isTrue()
            assertThat(missing.status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should accept SDK registration and metrics`() {
        runTest {
            // given a client token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when an SDK registers and sends metrics
            val register = anonymousHttpClient.post("/api/client/register") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"appName":"test","instanceId":"1","strategies":["default"],"started":"2026-12-08T00:00:00Z","interval":15000}""")
            }
            val metrics = anonymousHttpClient.post("/api/client/metrics") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"appName":"test","instanceId":"1","bucket":{"start":"2026-12-08T00:00:00Z","stop":"2026-12-08T00:01:00Z","toggles":{}}}""")
            }
            val anonymous = anonymousHttpClient.post("/api/client/metrics")

            // then both are accepted, anonymous calls are not
            assertThat(register.status).isEqualTo(HttpStatusCode.Accepted)
            assertThat(metrics.status).isEqualTo(HttpStatusCode.Accepted)
            assertThat(anonymous.status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }
}
