package io.aether.controllers

import io.aether.AetherIT
import io.aether.EDITORS
import io.aether.api.dto.EnvironmentCreateDto
import io.aether.api.dto.EnvironmentDto
import io.aether.api.dto.EnvironmentUpdateDto
import io.aether.api.dto.FeatureDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.apiTokenCreate
import io.aether.domain.environment.EnvironmentCreate
import io.aether.domain.environment.EnvironmentService
import io.aether.domain.feature.FeatureService
import io.aether.domain.featureCreate
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.aether.domain.uniqueName
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.ktor.client.call.body
import io.ktor.client.request.cookie
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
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

class EnvironmentControllerIT : AetherIT() {

    private val environmentService: EnvironmentService = application.koin().get()
    private val featureService: FeatureService = application.koin().get()
    private val apiTokenService: ApiTokenService = application.koin().get()

    @Test
    fun `should list seeded environments in display order`() {
        runTest {
            // when listing environments
            val response = httpClient.get("/api/admin/environments")

            // then the seeded environments come first, in order
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            assertThat(response.body<List<EnvironmentDto>>()).containsSubsequence(
                EnvironmentDto(name = "development", type = "development", sortOrder = 1),
                EnvironmentDto(name = "production", type = "production", sortOrder = 2),
            )
        }
    }

    @Test
    fun `should create environment where existing toggles are off`() {
        runTest {
            // given an existing toggle switched on in development
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            val name = uniqueName("staging")

            // when creating an environment
            val response = httpClient.post("/api/admin/environments") {
                contentType(ContentType.Application.Json)
                setBody(EnvironmentCreateDto(name = name, type = "preproduction", sortOrder = 5))
            }

            // then it is created and the toggle is off in it
            assertThat(response.status).isEqualTo(HttpStatusCode.Created)
            assertThat(response.body<EnvironmentDto>()).isEqualTo(EnvironmentDto(name = name, type = "preproduction", sortOrder = 5))
            val toggle = httpClient.get("/api/admin/features/${feature.name}").body<FeatureDto>()
            assertThat(toggle.environments.single { it.name == name }.enabled).isFalse()
            assertThat(toggle.environments.single { it.name == "development" }.enabled).isTrue()
        }
    }

    @Test
    fun `should place new environment after the last one by default`() {
        runTest {
            // given the current last position
            val last = environmentService.findAll().maxOf { it.sortOrder }

            // when creating an environment without a position
            val response = httpClient.post("/api/admin/environments") {
                contentType(ContentType.Application.Json)
                setBody(EnvironmentCreateDto(name = uniqueName("qa"), type = "test"))
            }

            // then it goes after the last one
            assertThat(response.status).isEqualTo(HttpStatusCode.Created)
            assertThat(response.body<EnvironmentDto>().sortOrder).isGreaterThan(last)
        }
    }

    @Test
    fun `should return 422 when environment name is taken`() {
        runTest {
            // when creating an environment named like a seeded one
            val response = httpClient.post("/api/admin/environments") {
                contentType(ContentType.Application.Json)
                setBody(EnvironmentCreateDto(name = "production", type = "production"))
            }

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(response.body<JsonNode>()["type"].asString()).isEqualTo("ENVIRONMENT_EXISTS")
        }
    }

    @Test
    fun `should return 400 for invalid name or type`() {
        runTest {
            // when creating environments with an uppercase name and with an unknown type
            val badName = httpClient.post("/api/admin/environments") {
                contentType(ContentType.Application.Json)
                setBody(EnvironmentCreateDto(name = "Staging.EU", type = "test"))
            }
            val badType = httpClient.post("/api/admin/environments") {
                contentType(ContentType.Application.Json)
                setBody(mapOf("name" to uniqueName("env"), "type" to "sandbox"))
            }

            // then both are rejected
            assertThat(badName.status).isEqualTo(HttpStatusCode.BadRequest)
            assertThat(badType.status).isEqualTo(HttpStatusCode.BadRequest)
        }
    }

    @Test
    fun `should update type and position`() {
        runTest {
            // given an environment
            val environment = environmentService.create(EnvironmentCreate(name = uniqueName("env"), type = "test", sortOrder = 10), TEST_ACTOR)

            // when changing its type and position
            val response = httpClient.put("/api/admin/environments/${environment.name}") {
                contentType(ContentType.Application.Json)
                setBody(EnvironmentUpdateDto(type = "production", sortOrder = 3))
            }

            // then both are updated
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            assertThat(response.body<EnvironmentDto>()).isEqualTo(
                EnvironmentDto(name = environment.name, type = "production", sortOrder = 3)
            )
            assertThat(environmentService.find(environment.name).type).isEqualTo("production")
        }
    }

    @Test
    fun `should return 404 when updating unknown environment`() {
        runTest {
            // when updating an environment that does not exist
            val response = httpClient.put("/api/admin/environments/${uniqueName("missing")}") {
                contentType(ContentType.Application.Json)
                setBody(EnvironmentUpdateDto(type = "test", sortOrder = 1))
            }

            // then it is not found
            assertThat(response.status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should delete environment with its toggle states`() {
        runTest {
            // given an environment with a toggle on in it
            val environment = environmentService.create(EnvironmentCreate(name = uniqueName("env"), type = "test", sortOrder = null), TEST_ACTOR)
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, environment.name, true, TEST_ACTOR)

            // when deleting it
            val response = httpClient.delete("/api/admin/environments/${environment.name}")

            // then it is gone and the toggle no longer lists it
            assertThat(response.status).isEqualTo(HttpStatusCode.NoContent)
            assertThrows<ResourceMissingException> { environmentService.find(environment.name) }
            assertThat(featureService.find(feature.name).environments.map { it.environment }).doesNotContain(environment.name)
        }
    }

    @Test
    fun `should refuse to delete environment that has API tokens`() {
        runTest {
            // given an environment with a client token
            val environment = environmentService.create(EnvironmentCreate(name = uniqueName("env"), type = "test", sortOrder = null), TEST_ACTOR)
            apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, environment.name), TEST_ACTOR)

            // when deleting it
            val response = httpClient.delete("/api/admin/environments/${environment.name}")

            // then it is refused and kept
            assertThat(response.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(response.body<JsonNode>()["type"].asString()).isEqualTo("ENVIRONMENT_HAS_TOKENS")
            assertThat(environmentService.find(environment.name).name).isEqualTo(environment.name)
        }
    }

    @Test
    fun `should return 404 when deleting unknown environment`() {
        runTest {
            // when deleting an environment that does not exist
            val response = httpClient.delete("/api/admin/environments/${uniqueName("missing")}")

            // then it is not found
            assertThat(response.status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should allow only admins to change environments`() {
        runTest {
            // when an editor tries to create an environment
            val response = anonymousHttpClient.post("/api/admin/environments") {
                cookie("access_token", accessToken(EDITORS))
                contentType(ContentType.Application.Json)
                setBody(EnvironmentCreateDto(name = uniqueName("env"), type = "test"))
            }

            // then it is forbidden
            assertThat(response.status).isEqualTo(HttpStatusCode.Forbidden)
            assertThat(response.body<JsonNode>()["permission"].asString()).isEqualTo("environment:write")
        }
    }
}
