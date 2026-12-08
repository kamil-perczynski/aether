package io.aether.controllers

import io.aether.api.dto.ClientFeatureDto
import io.aether.api.dto.ClientFeaturesDto
import io.aether.api.dto.ClientFeaturesQueryDto
import io.aether.api.dto.ClientStrategyDto
import io.aether.domain.feature.ClientFeature
import io.aether.domain.feature.FeatureService
import io.aether.domain.token.ApiTokenType
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.koin.core.annotation.Singleton
import tools.jackson.databind.json.JsonMapper
import java.security.MessageDigest
import java.util.HexFormat

@Singleton
class ClientApiController(
    private val featureService: FeatureService,
    private val sdkAuth: SdkAuth,
    private val jsonMapper: JsonMapper,
) : KtorController {

    override fun register(routing: Routing) {
        routing.route("/api/client") {
            get("/features") {
                val token = sdkAuth.authenticate(call, ApiTokenType.CLIENT) ?: return@get
                val body = jsonMapper.writeValueAsBytes(
                    ClientFeaturesDto(
                        version = 2,
                        features = featureService.clientFeatures(token.environment).map(::toClientDto),
                        query = ClientFeaturesQueryDto(environment = token.environment),
                    )
                )

                // SDKs poll every few seconds; the ETag lets them skip unchanged payloads
                val etag = "\"${HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body), 0, 16)}\""
                call.response.header(HttpHeaders.ETag, etag)
                if (call.request.headers[HttpHeaders.IfNoneMatch] == etag) {
                    call.respond(HttpStatusCode.NotModified)
                } else {
                    call.respondBytes(body, ContentType.Application.Json)
                }
            }

            get("/features/{featureName}") {
                val token = sdkAuth.authenticate(call, ApiTokenType.CLIENT) ?: return@get
                val feature = featureService.clientFeature(call.parameters["featureName"]!!, token.environment)
                call.respond(toClientDto(feature))
            }

            // Accepted so SDKs don't log errors; registrations and metrics aren't stored yet
            post("/register") {
                sdkAuth.authenticate(call, ApiTokenType.CLIENT) ?: return@post
                call.respond(HttpStatusCode.Accepted)
            }

            post("/metrics") {
                sdkAuth.authenticate(call, ApiTokenType.CLIENT) ?: return@post
                call.respond(HttpStatusCode.Accepted)
            }
        }
    }
}

private fun toClientDto(feature: ClientFeature): ClientFeatureDto {
    return ClientFeatureDto(
        name = feature.name,
        description = feature.description,
        type = feature.type,
        enabled = feature.enabled,
        stale = feature.stale,
        impressionData = feature.impressionData,
        project = feature.project,
        strategies = feature.strategies.map {
            ClientStrategyDto(
                name = it.name,
                parameters = it.parameters,
                constraints = it.constraints.map(::toConstraintDto),
                variants = it.variants.map(::toVariantDto),
            )
        },
        variants = feature.variants.map(::toVariantDto),
    )
}
