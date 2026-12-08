package io.aether.controllers

import io.aether.AetherIT
import io.aether.api.dto.ClientFeaturesDto
import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.FeatureListDto
import io.aether.api.dto.FeatureUpdateDto
import io.aether.api.dto.FrontendTogglesDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.apiTokenCreate
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.StrategyNames
import io.aether.domain.featureCreate
import io.aether.domain.strategyWrite
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin

class FeatureLifecycleIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()
    private val apiTokenService: ApiTokenService = application.koin().get()

    @Test
    fun `should edit description, type, stale flag and impression data`() {
        runTest {
            // given a release toggle with a description
            val feature = featureService.create(featureCreate(description = "Old"), TEST_ACTOR)

            // when changing everything but the description, then clearing the description
            val edited = httpClient.patch("/api/admin/features/${feature.name}") {
                contentType(ContentType.Application.Json)
                setBody(FeatureUpdateDto(type = "kill-switch", stale = true, impressionData = true))
            }.body<FeatureDto>()
            val cleared = httpClient.patch("/api/admin/features/${feature.name}") {
                contentType(ContentType.Application.Json)
                setBody(FeatureUpdateDto(description = " "))
            }.body<FeatureDto>()

            // then missing fields stayed, and the blank description cleared it
            assertThat(edited.description).isEqualTo("Old")
            assertThat(edited.type).isEqualTo("kill-switch")
            assertThat(edited.stale).isTrue()
            assertThat(edited.impressionData).isTrue()
            assertThat(edited.lastModifiedAt).isAfter(feature.lastModifiedAt)
            assertThat(cleared.description).isNull()
            assertThat(cleared.type).isEqualTo("kill-switch")
        }
    }

    @Test
    fun `should send stale and impression data to SDKs`() {
        runTest {
            // given a toggle marked stale with impression data, on in development
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            httpClient.patch("/api/admin/features/${feature.name}") {
                contentType(ContentType.Application.Json)
                setBody(FeatureUpdateDto(stale = true, impressionData = true))
            }
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when an SDK fetches toggles
            val client = anonymousHttpClient.get("/api/client/features") { header(HttpHeaders.Authorization, token.secret) }
                .body<ClientFeaturesDto>().features.single { it.name == feature.name }

            // then it sees both flags
            assertThat(client.stale).isTrue()
            assertThat(client.impressionData).isTrue()
        }
    }

    @Test
    fun `should reject unknown toggle types on edit`() {
        runTest {
            // given a toggle
            val feature = featureService.create(featureCreate(), TEST_ACTOR)

            // when changing it to an unknown type
            val response = httpClient.patch("/api/admin/features/${feature.name}") {
                contentType(ContentType.Application.Json)
                setBody("""{"type":"experimental"}""")
            }

            // then it is a bad request
            assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
        }
    }

    @Test
    fun `should archive a toggle out of every API and keep its name reserved`() {
        runTest {
            // given a toggle on in development, and SDK tokens
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            val client = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            val frontend = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"), TEST_ACTOR)

            // when archiving it
            val archived = httpClient.delete("/api/admin/features/${feature.name}")

            // then admin and SDK APIs no longer see it, the archive does, and the name can't be reused
            assertThat(archived.status).isEqualTo(HttpStatusCode.NoContent)
            assertThat(httpClient.get("/api/admin/features/${feature.name}").status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(httpClient.get("/api/admin/features").body<FeatureListDto>().features.map { it.name }).doesNotContain(feature.name)
            assertThat(
                anonymousHttpClient.get("/api/client/features") { header(HttpHeaders.Authorization, client.secret) }
                    .body<ClientFeaturesDto>().features.map { it.name }
            ).doesNotContain(feature.name)
            assertThat(
                anonymousHttpClient.get("/api/frontend") { header(HttpHeaders.Authorization, frontend.secret) }
                    .body<FrontendTogglesDto>().toggles.map { it.name }
            ).doesNotContain(feature.name)
            val archive = httpClient.get("/api/admin/archive").body<List<FeatureDto>>().single { it.name == feature.name }
            assertThat(archive.archivedAt).isNotNull()
            val reused = httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = feature.name))
            }
            assertThat(reused.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(reused.bodyAsText()).contains("archived")
        }
    }

    @Test
    fun `should restore an archived toggle with its configuration`() {
        runTest {
            // given an archived toggle that was on in development with a user list
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(feature.name, "development", strategyWrite(StrategyNames.USER_WITH_ID, mapOf("userIds" to "alice")), TEST_ACTOR)
            featureService.archive(feature.name, TEST_ACTOR)

            // when restoring it, and restoring it again
            val restored = httpClient.post("/api/admin/features/${feature.name}/restore")
            val again = httpClient.post("/api/admin/features/${feature.name}/restore")

            // then it is back as it was, and a second restore finds nothing archived
            assertThat(restored.status).isEqualTo(HttpStatusCode.OK)
            val body = restored.body<FeatureDto>()
            assertThat(body.archivedAt).isNull()
            val development = body.environments.single { it.name == "development" }
            assertThat(development.enabled).isTrue()
            assertThat(development.strategies.single().parameters).isEqualTo(mapOf("userIds" to "alice"))
            assertThat(again.status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should only delete archived toggles permanently`() {
        runTest {
            // given an active toggle and an archived one
            val active = featureService.create(featureCreate(), TEST_ACTOR)
            val archived = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.archive(archived.name, TEST_ACTOR)

            // when deleting both from the archive
            val activeDelete = httpClient.delete("/api/admin/archive/${active.name}")
            val archivedDelete = httpClient.delete("/api/admin/archive/${archived.name}")

            // then the active one is untouched and the archived one is gone, freeing its name
            assertThat(activeDelete.status).isEqualTo(HttpStatusCode.NotFound)
            assertThat(featureService.find(active.name).name).isEqualTo(active.name)
            assertThat(archivedDelete.status).isEqualTo(HttpStatusCode.NoContent)
            assertThat(httpClient.get("/api/admin/archive").body<List<FeatureDto>>().map { it.name }).doesNotContain(archived.name)
            val recreated = httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = archived.name))
            }
            assertThat(recreated.status).isEqualTo(HttpStatusCode.Created)
        }
    }
}
