package io.aether.controllers

import io.aether.api.dto.EnvironmentCreateDto
import io.aether.api.dto.EnvironmentDto
import io.aether.api.dto.EnvironmentUpdateDto
import io.aether.domain.environment.Environment
import io.aether.domain.environment.EnvironmentCreate
import io.aether.domain.environment.EnvironmentService
import io.aether.domain.environment.EnvironmentUpdate
import io.aether.infra.oidc.OidcAuthScheme
import io.github.ktor_batterypack.authz.PermissionChecker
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

@Singleton
class EnvironmentController(
    private val environmentService: EnvironmentService,
    private val jsonBinder: JsonBinder,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
    private val actors: ActorResolver,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            route("/api/admin/environments") {
                get {
                    permissionChecker.checkPermission(call.principal, ENVIRONMENT_READ)
                    call.respond(environmentService.findAll().map(::toEnvironmentDto))
                }

                post {
                    permissionChecker.checkPermission(call.principal, ENVIRONMENT_WRITE)
                    val request = jsonBinder.bindBody<EnvironmentCreateDto>(call, ApiValidator::validateEnvironmentCreate)
                    val environment = environmentService.create(
                        EnvironmentCreate(name = request.name, type = request.type, sortOrder = request.sortOrder),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(HttpStatusCode.Created, toEnvironmentDto(environment))
                }

                put("/{environment}") {
                    permissionChecker.checkPermission(call.principal, ENVIRONMENT_WRITE)
                    val request = jsonBinder.bindBody<EnvironmentUpdateDto>(call, ApiValidator::validateEnvironmentUpdate)
                    val environment = environmentService.update(
                        call.parameters["environment"]!!,
                        EnvironmentUpdate(type = request.type, sortOrder = request.sortOrder),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(toEnvironmentDto(environment))
                }

                delete("/{environment}") {
                    permissionChecker.checkPermission(call.principal, ENVIRONMENT_WRITE)
                    environmentService.delete(call.parameters["environment"]!!, actors.resolve(call, call.principal))
                    call.respond(HttpStatusCode.NoContent)
                }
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
