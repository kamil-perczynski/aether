package io.aether.controllers

import io.aether.api.dto.EnvironmentDto
import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.FeatureEnvironmentDto
import io.aether.api.dto.FeatureListDto
import io.aether.domain.feature.Environment
import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureCreate
import io.aether.domain.feature.FeatureErrorCode
import io.aether.domain.feature.FeatureRepo
import io.github.ktor_batterypack.core.exception.ErrorCodeException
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

/**
 * Admin API behind the UI. Not authenticated yet.
 */
@Singleton
class FeatureController(
    private val featureRepo: FeatureRepo,
    private val jsonBinder: JsonBinder,
) : KtorController {

    override fun register(routing: Routing) {
        routing.route("/api/admin") {
            get("/environments") {
                call.respond(featureRepo.findEnvironments().map(::toDto))
            }

            get("/features") {
                call.respond(
                    FeatureListDto(
                        environments = featureRepo.findEnvironments().map(::toDto),
                        features = featureRepo.findAll().map(::toDto),
                    )
                )
            }

            post("/features") {
                val request = jsonBinder.bindBody<FeatureCreateDto>(call, ApiValidator::validateFeatureCreate)
                val feature = featureRepo.create(
                    FeatureCreate(
                        name = request.name,
                        description = request.description?.takeIf { it.isNotBlank() },
                        type = request.type ?: "release",
                    )
                ) ?: throw ErrorCodeException(FeatureErrorCode.FEATURE_EXISTS)
                call.respond(HttpStatusCode.Created, toDto(feature))
            }

            get("/features/{featureName}") {
                call.respond(toDto(findFeature(call.parameters["featureName"]!!)))
            }

            delete("/features/{featureName}") {
                val name = call.parameters["featureName"]!!
                if (!featureRepo.delete(name)) throw ResourceMissingException(Feature::class.java, name)
                call.respond(HttpStatusCode.NoContent)
            }

            post("/features/{featureName}/environments/{environment}/{state}") {
                val name = call.parameters["featureName"]!!
                val environment = call.parameters["environment"]!!
                val enabled = when (call.parameters["state"]) {
                    "on" -> true
                    "off" -> false
                    else -> throw ResourceMissingException(Feature::class.java, name)
                }
                if (!featureRepo.setEnabled(name, environment, enabled)) {
                    featureRepo.findEnvironment(environment)
                        ?: throw ResourceMissingException(Environment::class.java, environment)
                    throw ResourceMissingException(Feature::class.java, name)
                }
                call.respond(toDto(findFeature(name)))
            }
        }
    }

    // Thrown here, not in the repo: the @Timed proxy wraps exceptions thrown from suspend methods
    private suspend fun findFeature(name: String): Feature =
        featureRepo.find(name) ?: throw ResourceMissingException(Feature::class.java, name)
}

private fun toDto(environment: Environment) = EnvironmentDto(
    name = environment.name,
    type = environment.type,
    sortOrder = environment.sortOrder,
)

private fun toDto(feature: Feature) = FeatureDto(
    name = feature.name,
    project = feature.project,
    description = feature.description,
    type = feature.type,
    stale = feature.stale,
    impressionData = feature.impressionData,
    environments = feature.environments.map {
        FeatureEnvironmentDto(name = it.environment.name, type = it.environment.type, enabled = it.enabled)
    },
    createdAt = feature.createdAt,
)
