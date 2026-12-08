package io.aether.controllers

import io.aether.api.dto.FrontendToggleDto
import io.aether.api.dto.FrontendTogglesDto
import io.aether.api.dto.FrontendVariantDto
import io.aether.api.dto.VariantPayloadDto
import io.aether.domain.evaluation.EvaluationContext
import io.aether.domain.feature.EvaluatedFeature
import io.aether.domain.feature.FeatureService
import io.aether.domain.token.ApiTokenType
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.origin
import io.ktor.server.request.httpMethod
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.options
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.koin.core.annotation.Singleton
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

private val PROPERTY_PARAMETER = Regex("""^properties\[(.+)]$""")
private val STANDARD_FIELDS = setOf("userId", "sessionId", "remoteAddress", "environment", "appName", "currentTime")

@Singleton
class FrontendApiController(
    private val featureService: FeatureService,
    private val sdkAuth: SdkAuth,
    private val jsonMapper: JsonMapper,
) : KtorController {

    override fun register(routing: Routing) {
        routing.route("/api/frontend") {
            // Browser SDKs call this from other origins; scoped here so the admin API stays same-origin
            install(CORS) {
                anyHost()
                allowMethod(HttpMethod.Get)
                allowMethod(HttpMethod.Post)
                allowHeaders { true }
                allowNonSimpleContentTypes = true
                exposeHeader(HttpHeaders.ETag)
            }

            get { respondToggles(call) }
            // Frontend SDKs switch to POST when `usePOSTrequests` is set
            post { respondToggles(call) }
            options("{...}") { call.respond(HttpStatusCode.OK) }
            options { call.respond(HttpStatusCode.OK) }

            post("/client/register") {
                sdkAuth.authenticate(call, ApiTokenType.FRONTEND) ?: return@post
                call.respond(HttpStatusCode.Accepted)
            }

            post("/client/metrics") {
                sdkAuth.authenticate(call, ApiTokenType.FRONTEND) ?: return@post
                call.respond(HttpStatusCode.Accepted)
            }
        }
    }

    private suspend fun respondToggles(call: ApplicationCall) {
        val token = sdkAuth.authenticate(call, ApiTokenType.FRONTEND) ?: return
        val fields = if (call.request.httpMethod == HttpMethod.Post) bodyFields(call) else queryFields(call)
        val context = toContext(fields, token.environment, call.request.origin.remoteAddress)
        val toggles = featureService.evaluateEnabled(token.environment, context).map(::toFrontendDto)
        call.respond(FrontendTogglesDto(toggles = toggles))
    }

    // Unleash reads custom fields from properties[name] and from unknown top-level parameters alike
    private fun queryFields(call: ApplicationCall): Map<String, String> {
        val fields = mutableMapOf<String, String>()
        call.request.queryParameters.forEach { name, values ->
            val value = values.firstOrNull() ?: return@forEach
            val property = PROPERTY_PARAMETER.matchEntire(name)?.groupValues?.get(1)
            fields[property ?: name] = value
        }
        return fields
    }

    // Frontend SDKs send {"context": {...}}; a bare context object is accepted too
    private suspend fun bodyFields(call: ApplicationCall): Map<String, String> {
        val text = call.receiveText()
        if (text.isBlank()) {
            return emptyMap()
        }
        val root = try {
            jsonMapper.readTree(text)
        } catch (_: JacksonException) {
            return emptyMap()
        }
        val context = root.get("context")?.takeIf { it.isObject } ?: root
        val fields = mutableMapOf<String, String>()
        for ((name, value) in context.properties()) {
            if (name == "properties" && value.isObject) {
                for ((property, propertyValue) in value.properties()) {
                    scalarText(propertyValue)?.let { fields[property] = it }
                }
            } else {
                scalarText(value)?.let { fields[name] = it }
            }
        }
        return fields
    }

    private fun scalarText(node: JsonNode): String? {
        return if (node.isValueNode && !node.isNull) node.asString() else null
    }

    // The token decides the environment; frontend SDKs often send "default" here
    private fun toContext(fields: Map<String, String>, environment: String, callerAddress: String): EvaluationContext {
        return EvaluationContext(
            userId = fields["userId"],
            sessionId = fields["sessionId"],
            remoteAddress = fields["remoteAddress"] ?: callerAddress,
            environment = environment,
            appName = fields["appName"],
            currentTime = fields["currentTime"],
            properties = fields - STANDARD_FIELDS,
        )
    }
}

private fun toFrontendDto(feature: EvaluatedFeature): FrontendToggleDto {
    return FrontendToggleDto(
        name = feature.name,
        enabled = feature.enabled,
        variant = FrontendVariantDto(
            name = feature.variant.name,
            enabled = feature.variant.enabled,
            featureEnabled = feature.enabled,
            payload = feature.variant.payload?.let { VariantPayloadDto(type = it.type, value = it.value) },
        ),
        impressionData = feature.impressionData,
    )
}
