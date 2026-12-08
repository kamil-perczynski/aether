package io.aether.controllers

import io.aether.api.dto.AuditEventDto
import io.aether.api.dto.AuditPageDto
import io.aether.domain.audit.AuditEvent
import io.aether.domain.audit.AuditQuery
import io.aether.domain.audit.AuditService
import io.aether.domain.audit.AuditTargetType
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

private const val DEFAULT_LIMIT = 50
private const val MAX_LIMIT = 200

@Singleton
class AuditController(
    private val auditService: AuditService,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            get("/api/admin/audit") {
                permissionChecker.checkPermission(call.principal, AUDIT_READ)
                val parameters = call.request.queryParameters
                val limit = (parameters["limit"]?.toIntOrNull() ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
                val events = auditService.find(
                    AuditQuery(
                        targetType = parameters["targetType"]?.let { type ->
                            AuditTargetType.entries.firstOrNull { it.name == type }
                                ?: throw IllegalArgumentException("Unknown targetType $type")
                        },
                        targetName = parameters["target"]?.takeIf { it.isNotBlank() },
                        environment = parameters["environment"]?.takeIf { it.isNotBlank() },
                        actor = parameters["actor"]?.takeIf { it.isNotBlank() },
                        before = parameters["before"]?.toLongOrNull(),
                        limit = limit,
                    )
                )
                call.respond(
                    AuditPageDto(
                        events = events.map(::toAuditEventDto),
                        nextBefore = events.lastOrNull()?.id?.takeIf { events.size == limit },
                    )
                )
            }
        }
    }
}

private fun toAuditEventDto(event: AuditEvent): AuditEventDto {
    return AuditEventDto(
        id = event.id,
        occurredAt = event.occurredAt,
        actorId = event.actor.id,
        actorName = event.actor.name,
        action = event.action.name,
        targetType = event.targetType.name,
        targetName = event.targetName,
        environment = event.environment,
        before = event.before,
        after = event.after,
    )
}
