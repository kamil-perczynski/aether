package io.aether.controllers

import io.aether.AetherIT
import io.aether.DEVELOPERS
import io.aether.EDITORS
import io.aether.READERS
import io.aether.api.dto.AuditPageDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.ImportValidationDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.constraint
import io.aether.domain.feature.ConstraintOperator
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.StrategyNames
import io.aether.domain.feature.VariantOverride
import io.aether.domain.feature.VariantPayload
import io.aether.domain.featureCreate
import io.aether.domain.strategyWrite
import io.aether.domain.uniqueName
import io.aether.domain.variantWrite
import io.ktor.client.call.body
import io.ktor.client.request.cookie
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

class FeatureTransferIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()
    private val jsonMapper: JsonMapper = application.koin().get()

    @Test
    fun `should export in Unleash's format`() {
        runTest {
            // given a toggle on in development with a constrained rollout, a strategy variant and toggle variants
            val feature = featureService.create(featureCreate(description = "Exported"), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(
                feature.name,
                "development",
                strategyWrite(
                    StrategyNames.FLEXIBLE_ROLLOUT,
                    mapOf("rollout" to "25"),
                    constraints = listOf(
                        constraint("country", ConstraintOperator.IN, listOf("PL")),
                        constraint("age", ConstraintOperator.NUM_GTE, value = "18"),
                    ),
                    variants = listOf(variantWrite("red", payload = VariantPayload("json", """{"c":1}"""))),
                ),
                TEST_ACTOR,
            )
            featureService.setVariants(
                feature.name,
                "development",
                listOf(variantWrite("a", overrides = listOf(VariantOverride("userId", listOf("qa"))))),
                TEST_ACTOR,
            )

            // when exporting it from development as a file
            val response = export(feature.name, "development", downloadFile = true)
            val json = jsonMapper.readTree(response.bodyAsText())

            // then it has Unleash's shape, down to omitting "value" on list constraints
            assertThat(response.headers[HttpHeaders.ContentDisposition]).contains("attachment").contains("-export.json")
            assertThat(json.propertyNames().toList()).containsExactly(
                "features", "featureStrategies", "featureEnvironments", "contextFields", "featureTags", "segments", "tagTypes", "dependencies", "links",
            )
            assertThat(json["features"].single()).isEqualTo(
                jsonMapper.readTree(
                    """{"name":"${feature.name}","type":"release","description":"Exported","project":"default","stale":false,"impressionData":false,"archived":false}"""
                )
            )
            val strategy = json["featureStrategies"].single()
            assertThat(strategy.propertyNames().toList()).containsExactly(
                "name", "id", "featureName", "title", "parameters", "constraints", "variants", "disabled", "segments",
            )
            assertThat(strategy["parameters"]["groupId"].asString()).isEqualTo(feature.name)
            assertThat(strategy["constraints"][0].has("value")).isFalse()
            assertThat(strategy["constraints"][1]["value"].asString()).isEqualTo("18")
            assertThat(strategy["variants"][0].propertyNames().toList()).containsExactly("name", "weight", "weightType", "stickiness", "payload")
            val environment = json["featureEnvironments"].single()
            assertThat(environment["enabled"].asBoolean()).isTrue()
            assertThat(environment["environment"].asString()).isEqualTo("development")
            assertThat(environment["variants"][0]["overrides"][0]["values"][0].asString()).isEqualTo("qa")
            assertThat((0 until json["contextFields"].size()).map { json["contextFields"][it]["name"].asString() }).containsExactly("country", "age")
        }
    }

    @Test
    fun `should import an export into another environment so it evaluates the same`() {
        runTest {
            // given a configured toggle in development, exported
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(
                feature.name, "development",
                strategyWrite(StrategyNames.USER_WITH_ID, mapOf("userIds" to "alice"), variants = listOf(variantWrite("red"))),
                TEST_ACTOR,
            )
            featureService.setVariants(feature.name, "development", listOf(variantWrite("a", weight = 300), variantWrite("b")), TEST_ACTOR)
            val exported = jsonMapper.readTree(export(feature.name, "development").bodyAsText())

            // when importing it into production
            val response = import(exported, "production")

            // then production matches development and the report says it was turned on
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val report = response.body<ImportValidationDto>()
            assertThat(report.updated).containsExactly(feature.name)
            assertThat(report.turnedOn).containsExactly(feature.name)
            val current = featureService.find(feature.name)
            val development = current.stateIn("development")
            val production = current.stateIn("production")
            assertThat(production.enabled).isTrue()
            assertThat(production.strategies.map { it.copy(id = development.strategies.single().id) }).isEqualTo(development.strategies)
            assertThat(production.variants).isEqualTo(development.variants)
        }
    }

    @Test
    fun `should create toggles from an Unleash export and skip what Aether doesn't model`() {
        runTest {
            // given an Unleash export with two new toggles, an archived one, tags, context fields and tag types
            val names = List(3) { uniqueName("IMPORTED") }
            val data = unleashExport(names)

            // when validating it and then importing it into development
            val validation = post("/api/admin/features-batch/validate", data, "development").body<ImportValidationDto>()
            val report = import(data, "development").body<ImportValidationDto>()

            // then the two active toggles are created with their state, strategy and variants; the rest is warned about
            assertThat(validation.errors).isEmpty()
            assertThat(validation.created).containsExactly(names[0], names[1])
            assertThat(validation.turnedOn).containsExactly(names[0])
            assertThat(validation.warnings.map { it.message }).anyMatch { it.contains("Archived in the export") }
                .anyMatch { it.contains("1 tags skipped") }.anyMatch { it.contains("1 context fields skipped") }
            assertThat(report.created).isEqualTo(validation.created)

            val first = httpClient.get("/api/admin/features/${names[0]}").body<FeatureDto>()
            assertThat(first.type).isEqualTo("permission")
            assertThat(first.description).isEqualTo("Imported from Unleash")
            val development = first.environments.single { it.name == "development" }
            assertThat(development.enabled).isTrue()
            assertThat(development.strategies.single().parameters).isEqualTo(mapOf("groupId" to names[0], "rollout" to "40", "stickiness" to "default"))
            assertThat(development.strategies.single().constraints.single().propertyValues).containsExactly("PL", "CZ")
            assertThat(development.strategies.single().variants.single().payload!!.value).isEqualTo("""{"color":"red"}""")
            assertThat(first.environments.single { it.name == "production" }.enabled).isFalse()
            assertThat(httpClient.get("/api/admin/features/${names[1]}").body<FeatureDto>().environments.single { it.name == "development" }.enabled).isFalse()
            assertThat(httpClient.get("/api/admin/features/${names[2]}").status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should reject the whole import when any toggle can't be imported`() {
        runTest {
            // given an export where one toggle uses a segment, one a custom strategy, and one is archived in Aether
            val names = List(3) { uniqueName("BROKEN") }
            featureService.create(featureCreate(name = names[2]), TEST_ACTOR)
            featureService.archive(names[2], TEST_ACTOR)
            val good = uniqueName("GOOD")
            val data = jsonMapper.readTree(
                """
                {"features": [
                   {"name": "${names[0]}", "type": "release"}, {"name": "${names[1]}", "type": "release"},
                   {"name": "${names[2]}", "type": "release"}, {"name": "$good", "type": "release"}],
                 "featureStrategies": [
                   {"name": "default", "featureName": "${names[0]}", "parameters": {}, "constraints": [], "segments": [7]},
                   {"name": "myCustomStrategy", "featureName": "${names[1]}", "parameters": {}, "constraints": []}],
                 "featureEnvironments": [{"featureName": "$good", "environment": "development", "enabled": true, "variants": []}]}
                """
            )

            // when validating and importing it
            val validation = post("/api/admin/features-batch/validate", data, "development").body<ImportValidationDto>()
            val import = import(data, "development")

            // then all three problems are reported and nothing, not even the good toggle, is imported
            assertThat(validation.errors.map { it.message }).anyMatch { it.contains("segments") }
                .anyMatch { it.contains("unknown strategy myCustomStrategy") }.anyMatch { it.contains("Archived in Aether") }
            assertThat(import.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
            assertThat(httpClient.get("/api/admin/features/$good").status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should need feature export and feature import`() {
        runTest {
            // given a toggle, an export of a new one, and readers, editors and developers; only admins hold both permissions
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            val data = unleashExport(listOf(uniqueName("GUARDED"), uniqueName("UNUSED"), uniqueName("UNUSED")))
            val exportBody = """{"features": ["${feature.name}"], "environment": "development"}"""

            // when each exports and imports
            val readerExport = anonymousHttpClient.post("/api/admin/features-batch/export") {
                cookie("access_token", accessToken(READERS))
                contentType(ContentType.Application.Json)
                setBody(exportBody)
            }
            val editorExport = anonymousHttpClient.post("/api/admin/features-batch/export") {
                cookie("access_token", accessToken(EDITORS))
                contentType(ContentType.Application.Json)
                setBody(exportBody)
            }
            val imports = listOf(EDITORS to "development", DEVELOPERS to "development", DEVELOPERS to "production").map { (group, environment) ->
                anonymousHttpClient.post("/api/admin/features-batch/import") {
                    cookie("access_token", accessToken(group))
                    contentType(ContentType.Application.Json)
                    setBody(importBody(data, environment))
                }
            }
            val validate = anonymousHttpClient.post("/api/admin/features-batch/validate") {
                cookie("access_token", accessToken(EDITORS))
                contentType(ContentType.Application.Json)
                setBody(importBody(data, "development"))
            }

            // then neither can export, and nobody without feature:import imports, write access or not
            assertThat(readerExport.status).isEqualTo(HttpStatusCode.Forbidden)
            assertThat(readerExport.bodyAsText()).contains("feature:export")
            assertThat(editorExport.status).isEqualTo(HttpStatusCode.Forbidden)
            assertThat(imports.map { it.status }).containsOnly(HttpStatusCode.Forbidden)
            assertThat(imports.first().bodyAsText()).contains("feature:import:development")
            assertThat(validate.status).isEqualTo(HttpStatusCode.Forbidden)
        }
    }

    @Test
    fun `should record imports in the audit log`() {
        runTest {
            // given an export of one new toggle
            val name = uniqueName("AUDITED")
            val data = unleashExport(listOf(name, uniqueName("UNUSED"), uniqueName("UNUSED")))

            // when an admin imports it into development
            val response = import(data, "development")

            // then each imported toggle has one import event with the state it got
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val events = httpClient.get("/api/admin/audit?target=$name").body<AuditPageDto>().events
            assertThat(events.map { it.action }).containsExactly("FEATURE_IMPORTED")
            assertThat(events.single().environment).isEqualTo("development")
            assertThat(events.single().actorName).isEqualTo("admin")
            assertThat(events.single().before).isNull()
            assertThat((events.single().after as Map<*, *>)["enabled"]).isEqualTo(true)
        }
    }

    private suspend fun export(name: String, environment: String, downloadFile: Boolean = false): HttpResponse {
        val response = httpClient.post("/api/admin/features-batch/export") {
            contentType(ContentType.Application.Json)
            setBody("""{"features": ["$name"], "environment": "$environment", "downloadFile": $downloadFile}""")
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        return response
    }

    private suspend fun import(data: JsonNode, environment: String): HttpResponse {
        return post("/api/admin/features-batch/import", data, environment)
    }

    private suspend fun post(path: String, data: JsonNode, environment: String): HttpResponse {
        return httpClient.post(path) {
            contentType(ContentType.Application.Json)
            setBody(importBody(data, environment))
        }
    }

    private fun importBody(data: JsonNode, environment: String): String {
        return """{"project": "default", "environment": "$environment", "data": $data}"""
    }

    // The shape of a real Unleash 6 export: the first toggle is on, the second off, the third archived
    private fun unleashExport(names: List<String>): JsonNode {
        return jsonMapper.readTree(
            """
            {
              "features": [
                {"name": "${names[0]}", "type": "permission", "description": "Imported from Unleash", "project": "default", "stale": false, "impressionData": false, "archived": false},
                {"name": "${names[1]}", "type": "release", "description": null, "project": "default", "stale": false, "impressionData": true, "archived": false},
                {"name": "${names[2]}", "type": "release", "description": "", "project": "default", "stale": true, "impressionData": false, "archived": true}
              ],
              "featureStrategies": [
                {"name": "flexibleRollout", "id": "5d42b771-028b-409c-ab96-e31bf6f272b4", "featureName": "${names[0]}", "title": null,
                 "parameters": {"groupId": "${names[0]}", "rollout": "40", "stickiness": "default"},
                 "constraints": [{"values": ["PL", "CZ"], "inverted": false, "operator": "IN", "contextName": "country", "caseInsensitive": false}],
                 "variants": [{"name": "red", "weight": 1000, "payload": {"type": "json", "value": "{\"color\":\"red\"}"}, "stickiness": "default", "weightType": "variable"}],
                 "disabled": false, "segments": []},
                {"name": "default", "id": "0b0e2a58-6f1a-4d50-9f39-9e0a6c8c2a11", "featureName": "${names[1]}", "title": "Everyone",
                 "parameters": {}, "constraints": [], "variants": [], "disabled": false, "segments": []}
              ],
              "featureEnvironments": [
                {"enabled": true, "featureName": "${names[0]}", "environment": "development", "variants": [], "name": "${names[0]}"},
                {"enabled": false, "featureName": "${names[1]}", "environment": "development", "variants": [], "name": "${names[1]}"}
              ],
              "contextFields": [{"name": "country", "description": "Customer country", "stickiness": false, "sortOrder": 1, "legalValues": [{"value": "PL"}]}],
              "featureTags": [{"featureName": "${names[0]}", "tagType": "simple", "tagValue": "team-a"}],
              "segments": [],
              "tagTypes": [{"name": "simple", "description": "Used to simplify filtering of features", "icon": "#", "color": null}],
              "dependencies": [],
              "links": []
            }
            """
        )
    }
}
