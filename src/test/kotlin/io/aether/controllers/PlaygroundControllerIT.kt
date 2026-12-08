package io.aether.controllers

import io.aether.AetherIT
import io.aether.READERS
import io.aether.api.dto.PlaygroundContextDto
import io.aether.api.dto.PlaygroundRequestDto
import io.aether.api.dto.PlaygroundResponseDto
import io.aether.api.dto.PlaygroundVariantDto
import io.aether.api.dto.VariantPayloadDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.constraint
import io.aether.domain.feature.ConstraintOperator
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.StrategyNames
import io.aether.domain.feature.VariantPayload
import io.aether.domain.featureCreate
import io.aether.domain.strategyWrite
import io.aether.domain.uniqueName
import io.aether.domain.variantWrite
import io.ktor.client.call.body
import io.ktor.client.request.cookie
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin

class PlaygroundControllerIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()

    @Test
    fun `should evaluate a toggle per environment and explain the strategies`() {
        runTest {
            // given a toggle on in development for Poland with a payload variant, off in production
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(
                feature.name,
                "development",
                strategyWrite(
                    StrategyNames.DEFAULT,
                    constraints = listOf(
                        constraint("country", ConstraintOperator.IN, listOf("PL")),
                        constraint("appVersion", ConstraintOperator.SEMVER_GT, value = "2.0.0"),
                    ),
                    variants = listOf(variantWrite("red", payload = VariantPayload("string", "#f00"))),
                ),
                TEST_ACTOR,
            )

            // when evaluating for a Polish user on 2.1.0 and on 1.0.0
            val match = playground(feature.name, PlaygroundContextDto(userId = "u1", properties = mapOf("country" to "PL", "appVersion" to "2.1.0")))
            val miss = playground(feature.name, PlaygroundContextDto(userId = "u1", properties = mapOf("country" to "PL", "appVersion" to "1.0.0")))

            // then development matches with the strategy's variant, production is off
            val development = match.features.single().environments.single { it.environment == "development" }
            assertThat(development.enabled).isTrue()
            assertThat(development.reason).isEqualTo("STRATEGY_MATCHED")
            assertThat(development.variant).isEqualTo(PlaygroundVariantDto(name = "red", enabled = true, payload = VariantPayloadDto("string", "#f00")))
            assertThat(development.variantSource).isEqualTo("STRATEGY")
            assertThat(development.strategies.single().constraints.map { it.matches }).containsExactly(true, true)
            val production = match.features.single().environments.single { it.environment == "production" }
            assertThat(production.enabled).isFalse()
            assertThat(production.reason).isEqualTo("ENVIRONMENT_DISABLED")

            // and the old version fails on the version constraint only
            val missed = miss.features.single().environments.single { it.environment == "development" }
            assertThat(missed.enabled).isFalse()
            assertThat(missed.reason).isEqualTo("NO_STRATEGY_MATCHED")
            assertThat(missed.strategies.single().constraints.map { it.matches }).containsExactly(true, false)
            assertThat(missed.variant.name).isEqualTo("disabled")
        }
    }

    @Test
    fun `should evaluate all toggles in the chosen environments`() {
        runTest {
            // given two toggles
            val first = featureService.create(featureCreate(), TEST_ACTOR)
            val second = featureService.create(featureCreate(), TEST_ACTOR)

            // when evaluating everything in production
            val response = httpClient.post("/api/admin/playground") {
                contentType(ContentType.Application.Json)
                setBody(PlaygroundRequestDto(environments = listOf("production")))
            }

            // then both are there, each with production only
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val features = response.body<PlaygroundResponseDto>().features
            assertThat(features.map { it.name }).contains(first.name, second.name)
            assertThat(features.flatMap { it.environments }.map { it.environment }).containsOnly("production")
        }
    }

    @Test
    fun `should return 404 for unknown environments or toggles and 403 without feature read`() {
        runTest {
            // when asking for things that don't exist, and without any group
            val environment = httpClient.post("/api/admin/playground") {
                contentType(ContentType.Application.Json)
                setBody(PlaygroundRequestDto(environments = listOf("nowhere")))
            }
            val feature = httpClient.post("/api/admin/playground") {
                contentType(ContentType.Application.Json)
                setBody(PlaygroundRequestDto(features = listOf(uniqueName("missing"))))
            }
            val reader = anonymousHttpClient.post("/api/admin/playground") {
                cookie("access_token", accessToken(READERS))
                contentType(ContentType.Application.Json)
                setBody(PlaygroundRequestDto())
            }
            val noGroup = anonymousHttpClient.post("/api/admin/playground") {
                cookie("access_token", accessToken())
                contentType(ContentType.Application.Json)
                setBody(PlaygroundRequestDto())
            }

            // then unknown names are 404, readers may use it, users without a group may not
            assertThat(environment.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(feature.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(reader.status).isEqualTo(HttpStatusCode.OK)
            assertThat(noGroup.status).isEqualTo(HttpStatusCode.Forbidden)
        }
    }

    private suspend fun playground(featureName: String, context: PlaygroundContextDto): PlaygroundResponseDto {
        val response = httpClient.post("/api/admin/playground") {
            contentType(ContentType.Application.Json)
            setBody(PlaygroundRequestDto(features = listOf(featureName), context = context))
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        return response.body()
    }
}
