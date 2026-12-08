package io.aether.controllers

import io.aether.api.dto.PlaygroundConstraintDto
import io.aether.api.dto.PlaygroundEvaluationDto
import io.aether.api.dto.PlaygroundFeatureDto
import io.aether.api.dto.PlaygroundRequestDto
import io.aether.api.dto.PlaygroundResponseDto
import io.aether.api.dto.PlaygroundStrategyDto
import io.aether.api.dto.PlaygroundVariantDto
import io.aether.api.dto.VariantPayloadDto
import io.aether.domain.evaluation.EvaluationContext
import io.aether.domain.evaluation.StrategyEvaluation
import io.aether.domain.feature.EnvironmentEvaluation
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.PlaygroundQuery
import io.aether.domain.feature.PlaygroundResult
import io.aether.infra.oidc.OidcAuthScheme
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.core.ktor.JsonBinder
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.server.auth.authenticateWith
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.post
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton

@Singleton
class PlaygroundController(
    private val featureService: FeatureService,
    private val jsonBinder: JsonBinder,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            post("/api/admin/playground") {
                permissionChecker.checkPermission(call.principal, FEATURE_READ)
                val request = jsonBinder.bindBody<PlaygroundRequestDto>(call, ApiValidator::validatePlaygroundRequest)
                val results = featureService.playground(toQuery(request))
                call.respond(PlaygroundResponseDto(features = results.map(::toFeatureDto)))
            }
        }
    }
}

private fun toQuery(request: PlaygroundRequestDto): PlaygroundQuery {
    val context = request.context
    return PlaygroundQuery(
        environments = request.environments.orEmpty(),
        features = request.features.orEmpty(),
        context = EvaluationContext(
            userId = context?.userId,
            sessionId = context?.sessionId,
            remoteAddress = context?.remoteAddress,
            appName = context?.appName,
            currentTime = context?.currentTime,
            properties = context?.properties.orEmpty(),
        ),
    )
}

private fun toFeatureDto(result: PlaygroundResult): PlaygroundFeatureDto {
    return PlaygroundFeatureDto(
        name = result.feature.name,
        type = result.feature.type,
        environments = result.environments.map(::toEvaluationDto),
    )
}

private fun toEvaluationDto(result: EnvironmentEvaluation): PlaygroundEvaluationDto {
    val evaluation = result.evaluation
    return PlaygroundEvaluationDto(
        environment = result.environment,
        enabled = evaluation.enabled,
        reason = evaluation.reason.name,
        variant = PlaygroundVariantDto(
            name = evaluation.variant.name,
            enabled = evaluation.variant.enabled,
            payload = evaluation.variant.payload?.let { VariantPayloadDto(type = it.type, value = it.value) },
        ),
        variantSource = evaluation.variantSource.name,
        strategies = evaluation.strategies.map(::toStrategyDto),
    )
}

private fun toStrategyDto(result: StrategyEvaluation): PlaygroundStrategyDto {
    return PlaygroundStrategyDto(
        id = result.strategy.id,
        name = result.strategy.name,
        title = result.strategy.title,
        parameters = result.strategy.parameters,
        disabled = result.strategy.disabled,
        enabled = result.enabled,
        parametersMatch = result.parametersMatch,
        constraints = result.constraints.map { PlaygroundConstraintDto(constraint = toConstraintDto(it.constraint), matches = it.matches) },
    )
}
