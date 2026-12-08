package io.aether.controllers

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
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
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics
import org.koin.core.annotation.Singleton
import tools.jackson.databind.json.JsonMapper
import java.security.MessageDigest
import java.util.HexFormat

@Singleton
class ClientApiController(
    private val featureService: FeatureService,
    private val sdkAuth: SdkAuth,
    private val sdkMetrics: SdkMetricsEndpoints,
    private val jsonMapper: JsonMapper,
    meterRegistry: MeterRegistry,
) : KtorController {

    // Serialized once per snapshot and environment, not once per poll
    private val payloads: Cache<String, ClientPayload> = Caffeine.newBuilder()
        .maximumSize(1_000)
        .recordStats()
        .build()

    init {
        CaffeineCacheMetrics.monitor(meterRegistry, payloads, "aether.client.payload")
    }

    override fun register(routing: Routing) {
        routing.route("/api/client") {
            get("/features") {
                val token = sdkAuth.authenticate(call, ApiTokenType.CLIENT) ?: return@get
                val payload = payload(token.environment)

                // SDKs poll every few seconds; the ETag lets them skip unchanged payloads
                call.response.header(HttpHeaders.ETag, payload.etag)
                if (call.request.headers[HttpHeaders.IfNoneMatch] == payload.etag) {
                    call.respond(HttpStatusCode.NotModified)
                } else {
                    call.respondBytes(payload.body, ContentType.Application.Json)
                }
            }

            get("/features/{featureName}") {
                val token = sdkAuth.authenticate(call, ApiTokenType.CLIENT) ?: return@get
                val feature = featureService.clientFeature(call.parameters["featureName"]!!, token.environment)
                call.respond(toClientDto(feature))
            }

            post("/register") { sdkMetrics.register(call, ApiTokenType.CLIENT) }
            post("/metrics") { sdkMetrics.metrics(call, ApiTokenType.CLIENT) }
        }
    }

    private suspend fun payload(environment: String): ClientPayload {
        val features = featureService.clientFeatures(environment)
        payloads.getIfPresent(environment)?.takeIf { it.snapshotId == features.snapshotId }?.let { return it }
        val body = jsonMapper.writeValueAsBytes(
            ClientFeaturesDto(
                version = 2,
                features = features.features.map(::toClientDto),
                query = ClientFeaturesQueryDto(environment = environment),
            )
        )
        val etag = "\"${HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body), 0, 16)}\""
        return ClientPayload(features.snapshotId, body, etag).also { payloads.put(environment, it) }
    }
}

private class ClientPayload(
    val snapshotId: Long,
    val body: ByteArray,
    val etag: String,
)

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
