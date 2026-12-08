package io.aether.controllers

import io.aether.api.dto.DevTokenRequestDto
import io.aether.api.dto.DevTokenResponseDto
import io.aether.infra.auth.AuthProps
import io.aether.infra.auth.JwtAuthScheme
import io.github.ktor_batterypack.core.ktor.JsonBinder
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.post
import org.koin.core.annotation.Singleton

/**
 * Mints tokens for local testing. Mounted only when `auth.devTokens` is true.
 */
@Singleton
class DevTokenController(
    private val authProps: AuthProps,
    private val authScheme: JwtAuthScheme,
    private val jsonBinder: JsonBinder,
) : KtorController {

    override fun register(routing: Routing) {
        if (!authProps.devTokens) return

        routing.post("/api/dev/token") {
            val request = jsonBinder.bindBody<DevTokenRequestDto>(call, ApiValidator::validateDevTokenRequest)
            call.respond(DevTokenResponseDto(accessToken = authScheme.issue(request.userId, request.groups)))
        }
    }
}
