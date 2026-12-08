package io.aether.controllers

import io.aether.AetherIT
import io.aether.DEVELOPERS
import io.aether.EDITORS
import io.aether.READERS
import io.aether.api.dto.PermissionsMatrixDto
import io.aether.api.dto.PermissionsRequestDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.feature.FeatureService
import io.aether.domain.featureCreate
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

class PermissionsPlaygroundIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()

    @Test
    fun `should show what a group may do in each environment and why`() {
        runTest {
            // when evaluating the developers group plus a group the configuration doesn't know
            val matrix = evaluate(listOf(DEVELOPERS, " nobody-knows ", DEVELOPERS))

            // then the unknown group is flagged and grants nothing
            assertThat(matrix.groups.map { it.name to it.configured }).containsExactly(DEVELOPERS to true, "nobody-knows" to false)
            assertThat(matrix.permissions).containsExactly("audit:read", "environment:read", "feature:read", "feature:write:development")

            // and switching is allowed in development through developers, but not in production
            val switch = matrix.environmentActions.single { it.id == "SWITCH_TOGGLES" }.cells.associateBy { it.environment }
            assertThat(switch.getValue("development").allowed).isTrue()
            assertThat(switch.getValue("development").via).isEqualTo("feature:write:development")
            assertThat(switch.getValue("development").viaGroups).containsExactly(DEVELOPERS)
            assertThat(switch.getValue("production").allowed).isFalse()
            assertThat(switch.getValue("production").requires).isEqualTo("feature:write:production")
            assertThat(switch.getValue("production").via).isNull()

            // and toggle-level actions follow the same rules as the API
            val global = matrix.globalActions.associate { it.id to it.cell.allowed }
            assertThat(global).containsEntry("READ_TOGGLES", true)
                .containsEntry("CREATE_TOGGLES", true)
                .containsEntry("ARCHIVE_TOGGLES", false)
                .containsEntry("EXPORT", false)
                .containsEntry("WRITE_API_TOKENS", false)
                .containsEntry("CLEAR_CACHES", false)
        }
    }

    @Test
    fun `should combine the permissions of every group`() {
        runTest {
            // when evaluating readers with editors, and no groups at all
            val combined = evaluate(listOf(READERS, EDITORS))
            val none = evaluate(emptyList())

            // then editors' feature:write applies everywhere, and no groups allow nothing
            val switch = combined.environmentActions.single { it.id == "SWITCH_TOGGLES" }
            assertThat(switch.cells).allMatch { it.allowed && it.via == "feature:write" && it.viaGroups == listOf(EDITORS) }
            assertThat(combined.globalActions.single { it.id == "READ_TOGGLES" }.cell.viaGroups).containsExactly(READERS, EDITORS)
            assertThat(none.environmentActions.flatMap { it.cells } + none.globalActions.map { it.cell }).noneMatch { it.allowed }
            assertThat(none.configuredGroups).contains(READERS, DEVELOPERS, EDITORS, "admins")
            val admins = evaluate(listOf("admins")).globalActions.single { it.id == "CLEAR_CACHES" }.cell
            assertThat(admins.allowed).isTrue()
            assertThat(admins.via).isEqualTo("cache:clear")
        }
    }

    @Test
    fun `should agree with what the API enforces`() {
        runTest {
            // given a toggle, and what the matrix says developers may switch
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val matrix = evaluate(listOf(DEVELOPERS))
            val predicted = matrix.environmentActions.single { it.id == "SWITCH_TOGGLES" }.cells
                .filter { it.environment == "development" || it.environment == "production" }

            // when a developer actually switches it in those environments
            val actual = predicted.map { cell ->
                anonymousHttpClient.post("/api/admin/features/${feature.name}/environments/${cell.environment}/on") {
                    cookie("access_token", accessToken(DEVELOPERS))
                }.status == HttpStatusCode.OK
            }

            // then the API allowed exactly what the matrix predicted
            assertThat(actual).isEqualTo(predicted.map { it.allowed })
            assertThat(actual).containsExactly(true, false)
        }
    }

    @Test
    fun `should need permission read`() {
        runTest {
            // when an editor opens the playground
            val response = anonymousHttpClient.post("/api/admin/permissions/evaluate") {
                cookie("access_token", accessToken(EDITORS))
                contentType(ContentType.Application.Json)
                setBody(PermissionsRequestDto(groups = listOf(EDITORS)))
            }

            // then it is forbidden: it reveals the whole group configuration
            assertThat(response.status).isEqualTo(HttpStatusCode.Forbidden)
        }
    }

    private suspend fun evaluate(groups: List<String>): PermissionsMatrixDto {
        val response = httpClient.post("/api/admin/permissions/evaluate") {
            contentType(ContentType.Application.Json)
            setBody(PermissionsRequestDto(groups = groups))
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        return response.body()
    }
}
