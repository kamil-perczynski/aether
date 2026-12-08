package io.aether.controllers

import io.aether.api.dto.EnvironmentDto
import io.aether.domain.environment.Environment
import io.aether.domain.environment.EnvironmentService
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import org.koin.core.annotation.Singleton

@Singleton
class EnvironmentController(private val environmentService: EnvironmentService) : KtorController {

    override fun register(routing: Routing) {
        routing.get("/api/admin/environments") {
            call.respond(environmentService.findAll().map(::toEnvironmentDto))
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
