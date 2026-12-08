package io.aether.controllers

import io.aether.AetherIT
import io.aether.EDITORS
import io.aether.READERS
import io.aether.api.dto.ApiTokenCreateDto
import io.aether.api.dto.ApiTokenDto
import io.aether.api.dto.AuditPageDto
import io.aether.api.dto.EnvironmentCreateDto
import io.aether.api.dto.EnvironmentUpdateDto
import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.FeatureUpdateDto
import io.aether.api.dto.StrategyWriteDto
import io.aether.api.dto.VariantDto
import io.aether.api.dto.VariantsWriteDto
import io.aether.domain.uniqueName
import io.ktor.client.call.body
import io.ktor.client.request.cookie
import io.ktor.client.request.delete
import io.ktor.client.request.get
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

class AuditLogIT : AetherIT() {

    @Test
    fun `should record every toggle change with the actor and what changed`() {
        runTest {
            // given an admin (subject test-admin, username admin) creating a toggle
            val name = uniqueName("audited")
            httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = name, description = "First"))
            }
            val base = "/api/admin/features/$name/environments/development"

            // when describing it, switching it, editing strategies and variants, and archiving and restoring it
            httpClient.patch("/api/admin/features/$name") {
                contentType(ContentType.Application.Json)
                setBody(FeatureUpdateDto(description = "Second"))
            }
            httpClient.post("$base/on")
            httpClient.post("$base/on")
            val added = httpClient.post("$base/strategies") {
                contentType(ContentType.Application.Json)
                setBody(StrategyWriteDto(name = "flexibleRollout", parameters = mapOf("rollout" to "10")))
            }.body<FeatureDto>()
            val strategyId = added.environments.single { it.name == "development" }.strategies.single().id
            httpClient.put("$base/strategies/$strategyId") {
                contentType(ContentType.Application.Json)
                setBody(StrategyWriteDto(name = "flexibleRollout", parameters = mapOf("rollout" to "50")))
            }
            httpClient.put("$base/variants") {
                contentType(ContentType.Application.Json)
                setBody(VariantsWriteDto(listOf(VariantDto(name = "blue", weightType = "variable"))))
            }
            httpClient.delete("$base/strategies/$strategyId")
            httpClient.post("$base/off")
            httpClient.delete("/api/admin/features/$name")
            httpClient.post("/api/admin/features/$name/restore")

            // then each change is one event, newest first; the repeated "on" changed nothing and isn't there
            val events = httpClient.get("/api/admin/audit?targetType=FEATURE&target=$name").body<AuditPageDto>().events
            assertThat(events.map { it.action }.reversed()).containsExactly(
                "FEATURE_CREATED", "FEATURE_UPDATED", "FEATURE_ENABLED", "STRATEGY_ADDED", "STRATEGY_UPDATED",
                "VARIANTS_UPDATED", "STRATEGY_DELETED", "FEATURE_DISABLED", "FEATURE_ARCHIVED", "FEATURE_RESTORED",
            )
            assertThat(events).allMatch { it.actorId == "test-admin" && it.actorName == "admin" && it.targetName == name }
            assertThat(events.filter { it.action.startsWith("STRATEGY") || it.action.startsWith("VARIANTS") || it.action == "FEATURE_ENABLED" })
                .allMatch { it.environment == "development" }

            val updated = events.single { it.action == "FEATURE_UPDATED" }
            assertThat((updated.before as Map<*, *>)["description"]).isEqualTo("First")
            assertThat((updated.after as Map<*, *>)["description"]).isEqualTo("Second")
            val strategy = events.single { it.action == "STRATEGY_UPDATED" }
            assertThat(((strategy.before as Map<*, *>)["parameters"] as Map<*, *>)["rollout"]).isEqualTo("10")
            assertThat(((strategy.after as Map<*, *>)["parameters"] as Map<*, *>)["rollout"]).isEqualTo("50")
            val variants = events.single { it.action == "VARIANTS_UPDATED" }
            assertThat(variants.before as List<*>).isEmpty()
            assertThat(((variants.after as List<*>).single() as Map<*, *>)["name"]).isEqualTo("blue")
        }
    }

    @Test
    fun `should record environment and token changes without secrets`() {
        runTest {
            // given an admin creating, changing and deleting an environment, and creating and revoking a token
            val environment = uniqueName("audit-env")
            httpClient.post("/api/admin/environments") {
                contentType(ContentType.Application.Json)
                setBody(EnvironmentCreateDto(name = environment, type = "test"))
            }
            httpClient.put("/api/admin/environments/$environment") {
                contentType(ContentType.Application.Json)
                setBody(EnvironmentUpdateDto(type = "production", sortOrder = 9))
            }
            val tokenName = uniqueName("audit-token")
            val token = httpClient.post("/api/admin/api-tokens") {
                contentType(ContentType.Application.Json)
                setBody(ApiTokenCreateDto(tokenName, ApiTokenCreateDto.Type.client, environment))
            }.body<ApiTokenDto>()
            httpClient.delete("/api/admin/api-tokens/${token.id}")
            httpClient.delete("/api/admin/environments/$environment")

            // when reading their audit trails
            val environmentEvents = httpClient.get("/api/admin/audit?targetType=ENVIRONMENT&target=$environment").body<AuditPageDto>().events
            val tokenEvents = httpClient.get("/api/admin/audit?targetType=API_TOKEN&target=$tokenName")

            // then all are there, and the token's secret appears nowhere
            assertThat(environmentEvents.map { it.action }).containsExactly("ENVIRONMENT_DELETED", "ENVIRONMENT_UPDATED", "ENVIRONMENT_CREATED")
            assertThat((environmentEvents[1].after as Map<*, *>)["type"]).isEqualTo("production")
            val tokenBody = tokenEvents.bodyAsText()
            assertThat(tokenEvents.body<AuditPageDto>().events.map { it.action }).containsExactly("API_TOKEN_REVOKED", "API_TOKEN_CREATED")
            assertThat(tokenBody).contains(environment).doesNotContain(token.secret).doesNotContain(token.secret.substringAfter("."))
        }
    }

    @Test
    fun `should page through events and filter by actor and environment`() {
        runTest {
            // given a toggle switched on and off in development five times
            val name = uniqueName("paged")
            httpClient.post("/api/admin/features") {
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = name))
            }
            repeat(5) {
                httpClient.post("/api/admin/features/$name/environments/development/on")
                httpClient.post("/api/admin/features/$name/environments/development/off")
            }

            // when reading its development events two at a time
            val pages = mutableListOf<AuditPageDto>()
            var before: Long? = null
            do {
                val page = httpClient.get("/api/admin/audit?target=$name&environment=development&limit=2" + (before?.let { "&before=$it" } ?: ""))
                    .body<AuditPageDto>()
                pages += page
                before = page.nextBefore
            } while (before != null)

            // then the ten switches come back across the pages, newest first, without repeats
            val events = pages.flatMap { it.events }
            assertThat(events).hasSize(10)
            assertThat(events.map { it.id }).doesNotHaveDuplicates().isSortedAccordingTo(Comparator.reverseOrder())
            assertThat(httpClient.get("/api/admin/audit?target=$name&actor=admin").body<AuditPageDto>().events).hasSize(11)
            assertThat(httpClient.get("/api/admin/audit?target=$name&actor=someone-else").body<AuditPageDto>().events).isEmpty()
        }
    }

    @Test
    fun `should name the actor by their preferred username from userinfo`() {
        runTest {
            // given an editor whose identity provider profile has a preferred username
            val subject = uniqueName("user")
            fakeIdp.registerProfile(subject, """{"sub":"$subject","preferred_username":"ada","email":"ada@example.com"}""")
            val name = uniqueName("named")

            // when they create a toggle
            anonymousHttpClient.post("/api/admin/features") {
                cookie("access_token", accessTokenFor(subject, EDITORS))
                contentType(ContentType.Application.Json)
                setBody(FeatureCreateDto(name = name))
            }

            // then the audit log shows the name people know them by, with the subject kept as id
            val event = httpClient.get("/api/admin/audit?target=$name").body<AuditPageDto>().events.single()
            assertThat(event.actorName).isEqualTo("ada")
            assertThat(event.actorId).isEqualTo(subject)
        }
    }

    @Test
    fun `should need audit read`() {
        runTest {
            // when a reader and a user without groups read the audit log
            val reader = anonymousHttpClient.get("/api/admin/audit") { cookie("access_token", accessToken(READERS)) }
            val noGroup = anonymousHttpClient.get("/api/admin/audit") { cookie("access_token", accessToken()) }

            // then readers may, the others may not
            assertThat(reader.status).isEqualTo(HttpStatusCode.OK)
            assertThat(noGroup.status).isEqualTo(HttpStatusCode.Forbidden)
        }
    }
}
