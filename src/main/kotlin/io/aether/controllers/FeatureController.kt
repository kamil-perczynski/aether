package io.aether.controllers

import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.FeatureEnvironmentDto
import io.aether.api.dto.FeatureListDto
import io.aether.domain.environment.EnvironmentService
import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureCreate
import io.aether.domain.feature.FeatureService
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.github.ktor_batterypack.core.ktor.JsonBinder
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.koin.core.annotation.Singleton

@Singleton
class FeatureController(
    private val featureService: FeatureService,
    private val environmentService: EnvironmentService,
    private val jsonBinder: JsonBinder,
) : KtorController {

    override fun register(routing: Routing) {
        routing.route("/api/admin/features") {
            get {
                call.respond(
                    FeatureListDto(
                        environments = environmentService.findAll().map(::toEnvironmentDto),
                        features = featureService.findAll().map(::toDto),
                    )
                )
            }

            post {
                val request = jsonBinder.bindBody<FeatureCreateDto>(call, ApiValidator::validateFeatureCreate)
                val feature = featureService.create(
                    FeatureCreate(name = request.name, description = request.description, type = request.type)
                )
                call.respond(HttpStatusCode.Created, toDto(feature))
            }

            get("/{featureName}") {
                call.respond(toDto(featureService.find(call.parameters["featureName"]!!)))
            }

            delete("/{featureName}") {
                featureService.delete(call.parameters["featureName"]!!)
                call.respond(HttpStatusCode.NoContent)
            }

            post("/{featureName}/environments/{environment}/{state}") {
                val name = call.parameters["featureName"]!!
                val enabled = when (call.parameters["state"]) {
                    "on" -> true
                    "off" -> false
                    else -> throw ResourceMissingException(Feature::class.java, name)
                }
                val feature = featureService.setEnabled(name, call.parameters["environment"]!!, enabled)
                call.respond(toDto(feature))
            }
        }
    }
}

private fun toDto(feature: Feature): FeatureDto {
    return FeatureDto(
        name = feature.name,
        project = feature.project,
        description = feature.description,
        type = feature.type,
        stale = feature.stale,
        impressionData = feature.impressionData,
        environments = feature.environments.map { FeatureEnvironmentDto(name = it.environment, enabled = it.enabled) },
        createdAt = feature.createdAt,
        lastModifiedAt = feature.lastModifiedAt,
    )
}
