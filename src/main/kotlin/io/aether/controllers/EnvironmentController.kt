package io.aether.controllers

import io.aether.api.dto.EnvironmentDto
import io.aether.domain.environment.Environment
import io.aether.domain.environment.EnvironmentService
import io.aether.infra.oidc.OidcAuthScheme
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.server.auth.authenticateWith
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton

@Singleton
class EnvironmentController(
    private val environmentService: EnvironmentService,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            get("/api/admin/environments") {
                permissionChecker.checkPermission(call.principal, ENVIRONMENT_READ)
                call.respond(environmentService.findAll().map(::toEnvironmentDto))
            }
        }
    }
}

internal fun toEnvironmentDto(environment: Environment): EnvironmentDto {
    return EnvironmentDto(
        name = environment.name,
        type = environment.type,
        sortOrder = environment.sortOrder,
    )
}
