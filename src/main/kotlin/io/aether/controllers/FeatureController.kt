package io.aether.controllers

import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.FeatureEnvironmentDto
import io.aether.api.dto.FeatureListDto
import io.aether.domain.environment.EnvironmentService
import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureCreate
import io.aether.domain.feature.FeatureService
import io.aether.infra.oidc.OidcAuthScheme
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.github.ktor_batterypack.core.ktor.JsonBinder
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticateWith
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton

@Singleton
class FeatureController(
    private val featureService: FeatureService,
    private val environmentService: EnvironmentService,
    private val jsonBinder: JsonBinder,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            route("/api/admin/features") {
                get {
                    permissionChecker.checkPermission(call.principal, FEATURE_READ)
                    call.respond(
                        FeatureListDto(
                            environments = environmentService.findAll().map(::toEnvironmentDto),
                            features = featureService.findAll().map(::toDto),
                        )
                    )
                }

                post {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    val request = jsonBinder.bindBody<FeatureCreateDto>(call, ApiValidator::validateFeatureCreate)
                    val feature = featureService.create(
                        FeatureCreate(name = request.name, description = request.description, type = request.type)
                    )
                    call.respond(HttpStatusCode.Created, toDto(feature))
                }

                get("/{featureName}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_READ)
                    call.respond(toDto(featureService.find(call.parameters["featureName"]!!)))
                }

                delete("/{featureName}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    featureService.delete(call.parameters["featureName"]!!)
                    call.respond(HttpStatusCode.NoContent)
                }

                post("/{featureName}/environments/{environment}/{state}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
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
