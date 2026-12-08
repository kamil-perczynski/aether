package io.aether.controllers

import io.aether.api.dto.ApiTokenCreateDto
import io.aether.api.dto.ApiTokenDto
import io.aether.domain.token.ApiToken
import io.aether.domain.token.ApiTokenCreate
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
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
import io.ktor.server.routing.route
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton

@Singleton
class ApiTokenController(
    private val apiTokenService: ApiTokenService,
    private val jsonBinder: JsonBinder,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
    private val actors: ActorResolver,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            route("/api/admin/api-tokens") {
                get {
                    permissionChecker.checkPermission(call.principal, API_TOKEN_READ)
                    call.respond(apiTokenService.findAll().map(::toDto))
                }

                post {
                    permissionChecker.checkPermission(call.principal, API_TOKEN_WRITE)
                    val request = jsonBinder.bindBody<ApiTokenCreateDto>(call, ApiValidator::validateApiTokenCreate)
                    val token = apiTokenService.create(
                        ApiTokenCreate(
                            name = request.tokenName,
                            type = ApiTokenType.valueOf(request.type.value.uppercase()),
                            environment = request.environment,
                        ),
                        actors.resolve(call, call.principal),
                    )
                    call.respond(HttpStatusCode.Created, toDto(token))
                }

                delete("/{id}") {
                    permissionChecker.checkPermission(call.principal, API_TOKEN_WRITE)
                    val id = call.parameters["id"]?.toLongOrNull()
                        ?: throw IllegalArgumentException("Invalid token id")
                    apiTokenService.delete(id, actors.resolve(call, call.principal))
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
}

private fun toDto(token: ApiToken): ApiTokenDto {
    return ApiTokenDto(
        id = token.id,
        tokenName = token.name,
        type = token.type.name.lowercase(),
        environment = token.environment,
        project = token.project,
        secret = token.secret,
        createdAt = token.createdAt,
    )
}
