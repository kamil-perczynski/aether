package io.aether.controllers

import io.aether.AetherIT
import io.aether.DEVELOPERS
import io.aether.EDITORS
import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureUpdateDto
import io.aether.api.dto.StrategyWriteDto
import io.aether.api.dto.VariantDto
import io.aether.api.dto.VariantsWriteDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.StrategyNames
import io.aether.domain.featureCreate
import io.aether.domain.strategyWrite
import io.aether.domain.uniqueName
import io.ktor.client.request.cookie
import io.ktor.client.request.delete
import io.ktor.client.request.patch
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

class EnvironmentPermissionsIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()

    @Test
    fun `should let developers change development only`() {
        runTest {
            // given a toggle with a strategy in each environment, and a developer
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val withDev = featureService.addStrategy(feature.name, "development", strategyWrite(StrategyNames.DEFAULT), TEST_ACTOR)
            val devStrategy = withDev.stateIn("development").strategies.single().id
            val withProd = featureService.addStrategy(feature.name, "production", strategyWrite(StrategyNames.DEFAULT), TEST_ACTOR)
            val prodStrategy = withProd.stateIn("production").strategies.single().id
            val developer = accessToken(DEVELOPERS)

            // when the developer makes every kind of environment change in both environments
            val results = listOf("development" to devStrategy, "production" to prodStrategy).associate { (environment, strategyId) ->
                val base = "/api/admin/features/${feature.name}/environments/$environment"
                environment to listOf(
                    anonymousHttpClient.post("$base/on") { cookie("access_token", developer) },
                    anonymousHttpClient.post("$base/strategies") {
                        cookie("access_token", developer)
                        contentType(ContentType.Application.Json)
                        setBody(StrategyWriteDto(name = "default"))
                    },
                    anonymousHttpClient.put("$base/strategies/$strategyId") {
                        cookie("access_token", developer)
                        contentType(ContentType.Application.Json)
                        setBody(StrategyWriteDto(name = "default", disabled = true))
                    },
                    anonymousHttpClient.put("$base/variants") {
                        cookie("access_token", developer)
                        contentType(ContentType.Application.Json)
                        setBody(VariantsWriteDto(listOf(VariantDto(name = "a", weightType = "variable"))))
                    },
                    anonymousHttpClient.delete("$base/strategies/$strategyId") { cookie("access_token", developer) },
                )
            }

            // then everything in development succeeds and everything in production is forbidden
            assertThat(results.getValue("development").map { it.status.value }).allMatch { it in 200..299 }
            assertThat(results.getValue("production").map { it.status }).containsOnly(HttpStatusCode.Forbidden)
            assertThat(results.getValue("production").first().bodyAsText()).contains("feature:write:production")
            assertThat(featureService.find(feature.name).stateIn("production").enabled).isFalse()
        }
    }

    @Test
    fun `should let developers create and describe toggles but not archive them`() {
        runTest {
            // given a developer and a toggle
            val developer = accessToken(DEVELOPERS)
            val existing = featureService.create(featureCreate(), TEST_ACTOR)

            // when the developer creates a toggle, edits one, and tries to archive one
            val created = anonymousHttpClient.post("/api/admin/features") {
                cookie("access_token", developer)
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = uniqueName("dev.created")))
            }
            val edited = anonymousHttpClient.patch("/api/admin/features/${existing.name}") {
                cookie("access_token", developer)
                contentType(ContentType.Application.Json)
                setBody(FeatureUpdateDto(description = "Described by a developer"))
            }
            val archived = anonymousHttpClient.delete("/api/admin/features/${existing.name}") { cookie("access_token", developer) }

            // then creating and editing work, archiving needs feature:write for all environments
            assertThat(created.status).isEqualTo(HttpStatusCode.Created)
            assertThat(edited.status).isEqualTo(HttpStatusCode.OK)
            assertThat(archived.status).isEqualTo(HttpStatusCode.Forbidden)
            assertThat(archived.bodyAsText()).contains("\"permission\":\"feature:write\"")
        }
    }

    @Test
    fun `should let editors change every environment`() {
        runTest {
            // given a toggle and an editor, whose feature:write covers all environments
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val editor = accessToken(EDITORS)

            // when the editor turns it on in production
            val response = anonymousHttpClient.post("/api/admin/features/${feature.name}/environments/production/on") {
                cookie("access_token", editor)
            }

            // then it is on
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            assertThat(featureService.find(feature.name).stateIn("production").enabled).isTrue()
        }
    }
}
