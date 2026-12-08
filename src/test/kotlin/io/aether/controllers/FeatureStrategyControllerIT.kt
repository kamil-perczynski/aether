package io.aether.controllers

import io.aether.AetherIT
import io.aether.READERS
import io.aether.api.dto.ConstraintDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.StrategyWriteDto
import io.aether.api.dto.VariantDto
import io.aether.api.dto.VariantOverrideDto
import io.aether.api.dto.VariantPayloadDto
import io.aether.api.dto.VariantsWriteDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.feature.FeatureService
import io.aether.domain.featureCreate
import io.ktor.client.call.body
import io.ktor.client.request.cookie
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin
import java.util.UUID

class FeatureStrategyControllerIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()

    @Test
    fun `should add strategies in order with defaults filled in`() {
        runTest {
            // given a toggle
            val feature = featureService.create(featureCreate(), TEST_ACTOR)

            // when adding a rollout for Poland and then a user list
            val rollout = httpClient.post("/api/admin/features/${feature.name}/environments/development/strategies") {
                contentType(ContentType.Application.Json)
                setBody(
                    StrategyWriteDto(
                        name = "flexibleRollout",
                        title = "Polish beta",
                        parameters = mapOf("rollout" to "25"),
                        constraints = listOf(ConstraintDto(contextName = "country", operator = "IN", propertyValues = listOf("PL"))),
                        variants = listOf(VariantDto(name = "red", weightType = "variable", payload = VariantPayloadDto("string", "#f00"))),
                    )
                )
            }
            val users = httpClient.post("/api/admin/features/${feature.name}/environments/development/strategies") {
                contentType(ContentType.Application.Json)
                setBody(StrategyWriteDto(name = "userWithId", parameters = mapOf("userIds" to "alice, bob")))
            }

            // then both are stored in development only, in order, with Unleash's defaults
            assertThat(rollout.status).isEqualTo(HttpStatusCode.Created)
            assertThat(users.status).isEqualTo(HttpStatusCode.Created)
            val updated = users.body<FeatureDto>()
            val strategies = updated.environments.single { it.name == "development" }.strategies
            assertThat(strategies.map { it.name }).containsExactly("flexibleRollout", "userWithId")
            assertThat(strategies.map { it.sortOrder }).containsExactly(0, 1)
            assertThat(strategies[0].title).isEqualTo("Polish beta")
            assertThat(strategies[0].parameters).isEqualTo(mapOf("rollout" to "25", "stickiness" to "default", "groupId" to feature.name))
            assertThat(strategies[0].constraints).containsExactly(
                ConstraintDto(contextName = "country", operator = "IN", propertyValues = listOf("PL"), inverted = false, caseInsensitive = false)
            )
            assertThat(strategies[0].variants).containsExactly(
                VariantDto(name = "red", weight = 1000, weightType = "variable", stickiness = "default", payload = VariantPayloadDto("string", "#f00"), overrides = emptyList())
            )
            assertThat(strategies[1].parameters).isEqualTo(mapOf("userIds" to "alice,bob"))
            assertThat(updated.environments.single { it.name == "production" }.strategies).isEmpty()
            assertThat(updated.lastModifiedAt).isAfter(feature.lastModifiedAt)
        }
    }

    @Test
    fun `should update and delete a strategy`() {
        runTest {
            // given a toggle with a 10% rollout
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val created = httpClient.post("/api/admin/features/${feature.name}/environments/production/strategies") {
                contentType(ContentType.Application.Json)
                setBody(StrategyWriteDto(name = "flexibleRollout", parameters = mapOf("rollout" to "10")))
            }.body<FeatureDto>()
            val id = created.environments.single { it.name == "production" }.strategies.single().id

            // when widening it to 50% and disabling it
            val updated = httpClient.put("/api/admin/features/${feature.name}/environments/production/strategies/$id") {
                contentType(ContentType.Application.Json)
                setBody(StrategyWriteDto(name = "flexibleRollout", parameters = mapOf("rollout" to "50", "stickiness" to "userId"), disabled = true))
            }

            // then it keeps its id with the new settings
            assertThat(updated.status).isEqualTo(HttpStatusCode.OK)
            val strategy = updated.body<FeatureDto>().environments.single { it.name == "production" }.strategies.single()
            assertThat(strategy.id).isEqualTo(id)
            assertThat(strategy.parameters["rollout"]).isEqualTo("50")
            assertThat(strategy.parameters["stickiness"]).isEqualTo("userId")
            assertThat(strategy.disabled).isTrue()

            // when deleting it, and deleting it again
            val deleted = httpClient.delete("/api/admin/features/${feature.name}/environments/production/strategies/$id")
            val again = httpClient.delete("/api/admin/features/${feature.name}/environments/production/strategies/$id")

            // then it is gone, and a second delete is 404
            assertThat(deleted.status).isEqualTo(HttpStatusCode.OK)
            assertThat(deleted.body<FeatureDto>().environments.single { it.name == "production" }.strategies).isEmpty()
            assertThat(again.status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should return 422 for invalid strategies and 400 for malformed ones`() {
        runTest {
            // given a toggle
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val url = "/api/admin/features/${feature.name}/environments/development/strategies"

            // when adding a rollout above 100%, a constraint without values and an unknown strategy
            val tooWide = httpClient.post(url) {
                contentType(ContentType.Application.Json)
                setBody(StrategyWriteDto(name = "flexibleRollout", parameters = mapOf("rollout" to "150")))
            }
            val noValues = httpClient.post(url) {
                contentType(ContentType.Application.Json)
                setBody(StrategyWriteDto(name = "default", constraints = listOf(ConstraintDto(contextName = "country", operator = "IN"))))
            }
            val unknown = httpClient.post(url) {
                contentType(ContentType.Application.Json)
                setBody("""{"name":"gradualRolloutRandom"}""")
            }

            // then the first two are unprocessable with a reason, the unknown one fails validation
            assertThat(tooWide.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(tooWide.bodyAsText()).contains("STRATEGY_INVALID", "rollout between 0 and 100")
            assertThat(noValues.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(noValues.bodyAsText()).contains("needs at least one value")
            assertThat(unknown.status).isEqualTo(HttpStatusCode.BadRequest)
        }
    }

    @Test
    fun `should return 404 for unknown toggle, environment or strategy`() {
        runTest {
            // given a toggle
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val body = StrategyWriteDto(name = "default")

            // when addressing things that don't exist
            val missingFeature = httpClient.post("/api/admin/features/missing-${UUID.randomUUID()}/environments/development/strategies") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val missingEnvironment = httpClient.post("/api/admin/features/${feature.name}/environments/nowhere/strategies") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val missingStrategy = httpClient.put("/api/admin/features/${feature.name}/environments/development/strategies/${UUID.randomUUID()}") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val malformedId = httpClient.delete("/api/admin/features/${feature.name}/environments/development/strategies/not-a-uuid")

            // then all are 404
            assertThat(missingFeature.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(missingEnvironment.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(missingStrategy.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(malformedId.status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should replace toggle variants with computed weights`() {
        runTest {
            // given a toggle
            val feature = featureService.create(featureCreate(), TEST_ACTOR)

            // when setting a fixed 20% variant, two variable ones and an override
            val response = httpClient.put("/api/admin/features/${feature.name}/environments/development/variants") {
                contentType(ContentType.Application.Json)
                setBody(
                    VariantsWriteDto(
                        listOf(
                            VariantDto(name = "control", weightType = "fix", weight = 200, stickiness = "sessionId"),
                            VariantDto(name = "blue", weightType = "variable", payload = VariantPayloadDto("json", """{"color":"blue"}""")),
                            VariantDto(
                                name = "green",
                                weightType = "variable",
                                overrides = listOf(VariantOverrideDto(contextName = "userId", propertyValues = listOf("qa-1"))),
                            ),
                        )
                    )
                )
            }

            // then the other 80% is split between the variable variants
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val variants = response.body<FeatureDto>().environments.single { it.name == "development" }.variants
            assertThat(variants.map { it.name to it.weight }).containsExactly("control" to 200, "blue" to 400, "green" to 400)
            assertThat(variants.map { it.stickiness }).containsOnly("sessionId")
            assertThat(variants[2].overrides).containsExactly(VariantOverrideDto(contextName = "userId", propertyValues = listOf("qa-1")))

            // when fixed weights don't add up to 100%
            val invalid = httpClient.put("/api/admin/features/${feature.name}/environments/development/variants") {
                contentType(ContentType.Application.Json)
                setBody(VariantsWriteDto(listOf(VariantDto(name = "only", weightType = "fix", weight = 500))))
            }

            // then it is rejected
            assertThat(invalid.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(invalid.bodyAsText()).contains("VARIANTS_INVALID")
        }
    }

    @Test
    fun `should not let readers change strategies or variants`() {
        runTest {
            // given a toggle
            val feature = featureService.create(featureCreate(), TEST_ACTOR)

            // when a reader tries to add a strategy and set variants
            val strategy = anonymousHttpClient.post("/api/admin/features/${feature.name}/environments/development/strategies") {
                cookie("access_token", accessToken(READERS))
                contentType(ContentType.Application.Json)
                setBody(StrategyWriteDto(name = "default"))
            }
            val variants = anonymousHttpClient.put("/api/admin/features/${feature.name}/environments/development/variants") {
                cookie("access_token", accessToken(READERS))
                contentType(ContentType.Application.Json)
                setBody(VariantsWriteDto(emptyList()))
            }

            // then both are forbidden
            assertThat(strategy.status).isEqualTo(HttpStatusCode.Forbidden)
            assertThat(variants.status).isEqualTo(HttpStatusCode.Forbidden)
        }
    }
}
