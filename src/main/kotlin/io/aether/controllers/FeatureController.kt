package io.aether.controllers

import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureListDto
import io.aether.api.dto.StrategyWriteDto
import io.aether.api.dto.VariantsWriteDto
import io.aether.domain.environment.EnvironmentService
import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureCreate
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.Strategy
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
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton
import java.util.UUID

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
                            features = featureService.findAll().map(::toFeatureDto),
                        )
                    )
                }

                post {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    val request = jsonBinder.bindBody<FeatureCreateDto>(call, ApiValidator::validateFeatureCreate)
                    val feature = featureService.create(
                        FeatureCreate(name = request.name, description = request.description, type = request.type)
                    )
                    call.respond(HttpStatusCode.Created, toFeatureDto(feature))
                }

                get("/{featureName}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_READ)
                    call.respond(toFeatureDto(featureService.find(call.parameters["featureName"]!!)))
                }

                delete("/{featureName}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    featureService.delete(call.parameters["featureName"]!!)
                    call.respond(HttpStatusCode.NoContent)
                }

                post("/{featureName}/environments/{environment}/strategies") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    val request = jsonBinder.bindBody<StrategyWriteDto>(call, ApiValidator::validateStrategyWrite)
                    val feature = featureService.addStrategy(
                        call.parameters["featureName"]!!,
                        call.parameters["environment"]!!,
                        toStrategyWrite(request),
                    )
                    call.respond(HttpStatusCode.Created, toFeatureDto(feature))
                }

                put("/{featureName}/environments/{environment}/strategies/{strategyId}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    val strategyId = strategyId(call.parameters["strategyId"]!!)
                    val request = jsonBinder.bindBody<StrategyWriteDto>(call, ApiValidator::validateStrategyWrite)
                    val feature = featureService.updateStrategy(
                        call.parameters["featureName"]!!,
                        call.parameters["environment"]!!,
                        strategyId,
                        toStrategyWrite(request),
                    )
                    call.respond(toFeatureDto(feature))
                }

                delete("/{featureName}/environments/{environment}/strategies/{strategyId}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    val feature = featureService.deleteStrategy(
                        call.parameters["featureName"]!!,
                        call.parameters["environment"]!!,
                        strategyId(call.parameters["strategyId"]!!),
                    )
                    call.respond(toFeatureDto(feature))
                }

                put("/{featureName}/environments/{environment}/variants") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    val request = jsonBinder.bindBody<VariantsWriteDto>(call, ApiValidator::validateVariantsWrite)
                    val feature = featureService.setVariants(
                        call.parameters["featureName"]!!,
                        call.parameters["environment"]!!,
                        request.variants.map(::toVariantWrite),
                    )
                    call.respond(toFeatureDto(feature))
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
                    call.respond(toFeatureDto(feature))
                }
            }
        }
    }
}

// A malformed id can't name an existing strategy
private fun strategyId(value: String): UUID {
    return try {
        UUID.fromString(value)
    } catch (_: IllegalArgumentException) {
        throw ResourceMissingException(Strategy::class.java, value)
    }
}
