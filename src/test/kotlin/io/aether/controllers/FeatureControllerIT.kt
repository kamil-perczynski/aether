package io.aether.controllers

import io.aether.AetherIT
import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.FeatureEnvironmentDto
import io.aether.api.dto.FeatureListDto
import io.aether.domain.feature.FeatureService
import io.aether.domain.featureCreate
import io.aether.domain.uniqueName
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.koin.ktor.plugin.koin
import tools.jackson.databind.JsonNode

class FeatureControllerIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()

    @Test
    fun `should create toggle disabled in every environment`() {
        runTest {
            // given a fresh toggle name
            val name = uniqueName("checkout.new-flow")

            // when creating the toggle
            val response = httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = name, type = "kill-switch", description = "New checkout"))
            }

            // then it is created off everywhere, modified when created
            assertThat(response.status).isEqualTo(HttpStatusCode.Created)
            val feature = response.body<FeatureDto>()
            assertThat(feature.name).isEqualTo(name)
            assertThat(feature.type).isEqualTo("kill-switch")
            assertThat(feature.description).isEqualTo("New checkout")
            assertThat(feature.project).isEqualTo("default")
            assertThat(seeded(feature.environments)).containsExactly(
                FeatureEnvironmentDto(name = "development", enabled = false, strategies = emptyList(), variants = emptyList()),
                FeatureEnvironmentDto(name = "production", enabled = false, strategies = emptyList(), variants = emptyList()),
            )
            assertThat(feature.lastModifiedAt).isEqualTo(feature.createdAt)
            assertThat(featureService.find(name).name).isEqualTo(name)
        }
    }

    @Test
    fun `should default type to release and drop blank description`() {
        runTest {
            // when creating a toggle without a type and with a blank description
            val response = httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = uniqueName("dark-mode"), description = "  "))
            }

            // then it is a release toggle without description
            assertThat(response.status).isEqualTo(HttpStatusCode.Created)
            val feature = response.body<FeatureDto>()
            assertThat(feature.type).isEqualTo("release")
            assertThat(feature.description).isNull()
        }
    }

    @Test
    fun `should return 422 when toggle name is taken`() {
        runTest {
            // given an existing toggle
            val existing = featureService.create(featureCreate())

            // when creating it again
            val response = httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = existing.name))
            }

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(response.body<JsonNode>()["type"].asString()).isEqualTo("FEATURE_EXISTS")
        }
    }

    @Test
    fun `should return 400 for invalid toggle name`() {
        runTest {
            // when creating a toggle with spaces in the name
            val response = httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = "dark mode"))
            }

            // then validation fails on the name
            assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
            assertThat(response.body<JsonNode>()["validation"].has("name")).isTrue()
        }
    }

    @Test
    fun `should return 400 for unknown toggle type`() {
        runTest {
            // when creating a toggle with an unsupported type
            val response = httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = uniqueName("dark-mode"), type = "gradual"))
            }

            // then validation fails on the type
            assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
            assertThat(response.body<JsonNode>()["validation"].has("type")).isTrue()
        }
    }

    @Test
    fun `should list toggles alphabetically with environments`() {
        runTest {
            // given two toggles sharing a unique prefix, one on in production
            val prefix = uniqueName("list")
            featureService.create(featureCreate(name = "$prefix-zeta"))
            featureService.create(featureCreate(name = "$prefix-alpha"))
            featureService.setEnabled("$prefix-alpha", "production", true)

            // when listing
            val response = httpClient.get("/api/admin/features")

            // then both are returned in name order alongside the environments
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val list = response.body<FeatureListDto>()
            assertThat(list.environments.map { it.name }).containsSubsequence("development", "production")
            val own = list.features.filter { it.name.startsWith(prefix) }
            assertThat(own.map { it.name }).containsExactly("$prefix-alpha", "$prefix-zeta")
            assertThat(seeded(own[0].environments).map { it.enabled }).containsExactly(false, true)
        }
    }

    @Test
    fun `should turn toggle on and off per environment and track last modification`() {
        runTest {
            // given a toggle
            val created = featureService.create(featureCreate())

            // when turning it on in development
            val on = httpClient.post("/api/admin/features/${created.name}/environments/development/on")

            // then only development is on and the toggle counts as modified
            assertThat(on.status).isEqualTo(HttpStatusCode.OK)
            val enabled = on.body<FeatureDto>()
            assertThat(seeded(enabled.environments).map { it.enabled }).containsExactly(true, false)
            assertThat(enabled.lastModifiedAt).isAfter(created.lastModifiedAt)
            assertThat(enabled.createdAt).isEqualTo(created.createdAt)

            // when turning it off again
            val off = httpClient.post("/api/admin/features/${created.name}/environments/development/off")

            // then it is off everywhere and modified again
            val disabled = off.body<FeatureDto>()
            assertThat(seeded(disabled.environments).map { it.enabled }).containsExactly(false, false)
            assertThat(disabled.lastModifiedAt).isAfter(enabled.lastModifiedAt)
            assertThat(featureService.find(created.name).isEnabledIn("development")).isFalse()
        }
    }

    @Test
    fun `should not modify toggle when it already has the requested state`() {
        runTest {
            // given a toggle that is on in development
            val created = featureService.create(featureCreate())
            val enabled = featureService.setEnabled(created.name, "development", true)

            // when turning it on in development again
            val response = httpClient.post("/api/admin/features/${created.name}/environments/development/on")

            // then it stays on and does not count as modified
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val body = response.body<FeatureDto>()
            assertThat(seeded(body.environments).map { it.enabled }).containsExactly(true, false)
            assertThat(body.lastModifiedAt).isEqualTo(enabled.lastModifiedAt)
        }
    }

    @Test
    fun `should return 404 when toggling unknown toggle or environment`() {
        runTest {
            // given a toggle
            val feature = featureService.create(featureCreate())

            // when toggling a toggle that was never created, a missing environment, or using an unknown state
            val missingFeature = httpClient.post("/api/admin/features/${uniqueName("missing")}/environments/development/on")
            val missingEnvironment = httpClient.post("/api/admin/features/${feature.name}/environments/staging/on")
            val unknownState = httpClient.post("/api/admin/features/${feature.name}/environments/development/maybe")

            // then each is 404 and nothing changed
            assertThat(missingFeature.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(missingEnvironment.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(missingEnvironment.body<JsonNode>()["entity_type"].asString()).isEqualTo("Environment")
            assertThat(unknownState.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(featureService.find(feature.name).lastModifiedAt).isEqualTo(feature.lastModifiedAt)
        }
    }

    @Test
    fun `should get toggle by name`() {
        runTest {
            // given a toggle on in production
            val created = featureService.create(featureCreate(description = "Dark theme"))
            val feature = featureService.setEnabled(created.name, "production", true)

            // when fetching it
            val response = httpClient.get("/api/admin/features/${feature.name}")

            // then it is returned with its state
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val body = response.body<FeatureDto>()
            assertThat(body.description).isEqualTo("Dark theme")
            assertThat(seeded(body.environments).map { it.enabled }).containsExactly(false, true)
            assertThat(body.createdAt).isEqualTo(feature.createdAt)
            assertThat(body.lastModifiedAt).isEqualTo(feature.lastModifiedAt)
        }
    }

    @Test
    fun `should return 404 for unknown toggle`() {
        runTest {
            // when fetching a toggle that was never created
            val response = httpClient.get("/api/admin/features/${uniqueName("missing")}")

            // then it is 404
            assertThat(response.status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should delete toggle`() {
        runTest {
            // given a toggle that is on
            val feature = featureService.create(featureCreate())
            featureService.setEnabled(feature.name, "development", true)

            // when deleting it
            val response = httpClient.delete("/api/admin/features/${feature.name}")

            // then it is gone
            assertThat(response.status).isEqualTo(HttpStatusCode.NoContent)
            assertThrows<ResourceMissingException> { featureService.find(feature.name) }
            assertThat(httpClient.delete("/api/admin/features/${feature.name}").status).isEqualTo(HttpStatusCode.NotFound)
        }
    }
}

// Other tests add environments to the shared database; only the seeded ones are known here
private fun seeded(environments: List<FeatureEnvironmentDto>): List<FeatureEnvironmentDto> {
    return environments.filter { it.name == "development" || it.name == "production" }
}
