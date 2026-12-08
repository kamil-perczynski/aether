package io.aether.controllers

import io.aether.api.dto.AppUsageDto
import io.aether.api.dto.EnvironmentUsageDto
import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureListDto
import io.aether.api.dto.FeatureUpdateDto
import io.aether.api.dto.FeatureUsageDto
import io.aether.api.dto.StrategyWriteDto
import io.aether.api.dto.UsageCountsDto
import io.aether.api.dto.VariantsWriteDto
import io.aether.domain.environment.EnvironmentService
import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureCreate
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.FeatureUpdate
import io.aether.domain.feature.Strategy
import io.aether.domain.metrics.FeatureUsage
import io.aether.domain.metrics.MetricsService
import io.aether.domain.metrics.UsageCounts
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
import io.ktor.server.routing.patch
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
    private val metricsService: MetricsService,
    private val jsonBinder: JsonBinder,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
    private val featureAccess: FeatureAccess,
    private val actors: ActorResolver,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            route("/api/admin/features") {
                get {
                    permissionChecker.checkPermission(call.principal, FEATURE_READ)
                    val lastEvaluated = metricsService.lastEvaluated()
                    call.respond(
                        FeatureListDto(
                            environments = environmentService.findAll().map(::toEnvironmentDto),
                            features = featureService.findAll().map { toFeatureDto(it, lastEvaluated[it.name]) },
                        )
                    )
                }

                post {
                    featureAccess.checkWriteAny(call.principal)
                    val request = jsonBinder.bindBody<FeatureCreateDto>(call, ApiValidator::validateFeatureCreate)
                    val feature = featureService.create(
                        FeatureCreate(name = request.name, description = request.description, type = request.type),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(HttpStatusCode.Created, toFeatureDto(feature, null))
                }

                get("/{featureName}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_READ)
                    val name = call.parameters["featureName"]!!
                    call.respond(toFeatureDto(featureService.find(name), metricsService.lastEvaluated()[name]))
                }

                patch("/{featureName}") {
                    featureAccess.checkWriteAny(call.principal)
                    val request = jsonBinder.bindBody<FeatureUpdateDto>(call, ApiValidator::validateFeatureUpdate)
                    val name = call.parameters["featureName"]!!
                    val feature = featureService.update(
                        name,
                        FeatureUpdate(
                            description = request.description,
                            type = request.type,
                            stale = request.stale,
                            impressionData = request.impressionData,
                        ),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(toFeatureDto(feature, metricsService.lastEvaluated()[name]))
                }

                // Archiving takes the toggle away from every environment's SDKs
                delete("/{featureName}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    featureService.archive(call.parameters["featureName"]!!, actors.resolve(call, call.principal))
                    call.respond(HttpStatusCode.NoContent)
                }

                post("/{featureName}/restore") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    val feature = featureService.restore(call.parameters["featureName"]!!, actors.resolve(call, call.principal))
                    call.respond(toFeatureDto(feature, null))
                }

                get("/{featureName}/usage") {
                    permissionChecker.checkPermission(call.principal, FEATURE_READ)
                    call.respond(toUsageDto(metricsService.usage(call.parameters["featureName"]!!)))
                }

                post("/{featureName}/environments/{environment}/strategies") {
                    val environment = call.parameters["environment"]!!
                    featureAccess.checkWriteIn(call.principal, environment)
                    val request = jsonBinder.bindBody<StrategyWriteDto>(call, ApiValidator::validateStrategyWrite)
                    val feature = featureService.addStrategy(
                        call.parameters["featureName"]!!,
                        environment,
                        toStrategyWrite(request),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(HttpStatusCode.Created, toFeatureDto(feature, null))
                }

                put("/{featureName}/environments/{environment}/strategies/{strategyId}") {
                    val environment = call.parameters["environment"]!!
                    featureAccess.checkWriteIn(call.principal, environment)
                    val strategyId = strategyId(call.parameters["strategyId"]!!)
                    val request = jsonBinder.bindBody<StrategyWriteDto>(call, ApiValidator::validateStrategyWrite)
                    val feature = featureService.updateStrategy(
                        call.parameters["featureName"]!!,
                        environment,
                        strategyId,
                        toStrategyWrite(request),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(toFeatureDto(feature, null))
                }

                delete("/{featureName}/environments/{environment}/strategies/{strategyId}") {
                    val environment = call.parameters["environment"]!!
                    featureAccess.checkWriteIn(call.principal, environment)
                    val feature = featureService.deleteStrategy(
                        call.parameters["featureName"]!!,
                        environment,
                        strategyId(call.parameters["strategyId"]!!),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(toFeatureDto(feature, null))
                }

                put("/{featureName}/environments/{environment}/variants") {
                    val environment = call.parameters["environment"]!!
                    featureAccess.checkWriteIn(call.principal, environment)
                    val request = jsonBinder.bindBody<VariantsWriteDto>(call, ApiValidator::validateVariantsWrite)
                    val feature = featureService.setVariants(
                        call.parameters["featureName"]!!,
                        environment,
                        request.variants.map(::toVariantWrite),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(toFeatureDto(feature, null))
                }

                post("/{featureName}/environments/{environment}/{state}") {
                    val environment = call.parameters["environment"]!!
                    featureAccess.checkWriteIn(call.principal, environment)
                    val name = call.parameters["featureName"]!!
                    val enabled = when (call.parameters["state"]) {
                        "on" -> true
                        "off" -> false
                        else -> throw ResourceMissingException(Feature::class.java, name)
                    }
                    val feature = featureService.setEnabled(name, environment, enabled, actors.resolve(call, call.principal))
                    call.respond(toFeatureDto(feature, null))
                }
            }

            route("/api/admin/archive") {
                get {
                    permissionChecker.checkPermission(call.principal, FEATURE_READ)
                    call.respond(featureService.findArchived().map { toFeatureDto(it, null) })
                }

                delete("/{featureName}") {
                    permissionChecker.checkPermission(call.principal, FEATURE_WRITE)
                    featureService.delete(call.parameters["featureName"]!!, actors.resolve(call, call.principal))
                    call.respond(HttpStatusCode.NoContent)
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

private fun toUsageDto(usage: FeatureUsage): FeatureUsageDto {
    return FeatureUsageDto(
        feature = usage.featureName,
        lastEvaluatedAt = usage.lastEvaluatedAt,
        environments = usage.environments.map {
            EnvironmentUsageDto(
                environment = it.environment,
                last24h = toCountsDto(it.last24h),
                last7d = toCountsDto(it.last7d),
                variants7d = it.variants7d,
                lastEvaluatedAt = it.lastEvaluatedAt,
            )
        },
        apps = usage.apps.map { AppUsageDto(appName = it.appName, environment = it.environment, lastSeen = it.lastSeen) },
    )
}

private fun toCountsDto(counts: UsageCounts): UsageCountsDto {
    return UsageCountsDto(yes = counts.yes, no = counts.no)
}
