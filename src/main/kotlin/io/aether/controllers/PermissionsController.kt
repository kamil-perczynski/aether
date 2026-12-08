package io.aether.controllers

import io.aether.api.dto.ActionCellDto
import io.aether.api.dto.EnvironmentActionDto
import io.aether.api.dto.GlobalActionDto
import io.aether.api.dto.GroupGrantDto
import io.aether.api.dto.PermissionsMatrixDto
import io.aether.api.dto.PermissionsRequestDto
import io.aether.domain.environment.EnvironmentService
import io.aether.infra.oidc.AetherAuth
import io.aether.infra.oidc.OidcAuthScheme
import io.github.ktor_batterypack.authz.AuthzProps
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

/** Answers "what could someone in these groups do?" with the same rules the API enforces. */
@Singleton
class PermissionsController(
    private val environmentService: EnvironmentService,
    private val jsonBinder: JsonBinder,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
    private val authzProps: AuthzProps,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            post("/api/admin/permissions/evaluate") {
                permissionChecker.checkPermission(call.principal, PERMISSION_READ)
                val request = jsonBinder.bindBody<PermissionsRequestDto>(call, ApiValidator::validatePermissionsRequest)
                val groups = request.groups.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                val permissions = permissionChecker.findPermissions(AetherAuth(id = "permissions-playground", groups = groups.toSet(), username = null))
                val environments = environmentService.findAll().map { it.name }

                call.respond(
                    PermissionsMatrixDto(
                        groups = groups.map { group ->
                            val configured = authzProps.groups[group]
                            GroupGrantDto(name = group, configured = configured != null, permissions = configured?.permissions.orEmpty().sorted())
                        },
                        configuredGroups = authzProps.groups.keys.sorted(),
                        permissions = permissions.sorted(),
                        environments = environments,
                        environmentActions = AccessAction.entries.filter { it.perEnvironment }.map { action ->
                            EnvironmentActionDto(
                                id = action.name,
                                label = action.label,
                                cells = environments.map { toCell(action, permissions, groups, it) },
                            )
                        },
                        globalActions = AccessAction.entries.filter { !it.perEnvironment }.map { action ->
                            GlobalActionDto(id = action.name, label = action.label, cell = toCell(action, permissions, groups, null))
                        },
                    )
                )
            }
        }
    }

    private fun toCell(action: AccessAction, permissions: Set<String>, groups: List<String>, environment: String?): ActionCellDto {
        val via = action.requirement.grantedBy(permissions, environment)
        return ActionCellDto(
            environment = environment,
            allowed = via != null,
            requires = required(action.requirement, environment),
            via = via,
            viaGroups = via?.let { permission -> groups.filter { authzProps.groups[it]?.permissions?.contains(permission) == true } }.orEmpty(),
        )
    }

    // What to grant to allow it: the narrowest permission that would do
    private fun required(requirement: Requirement, environment: String?): String {
        return when (requirement) {
            is Exact -> requirement.permission
            is InEnvironment -> environment?.let { "${requirement.permission}:$it" } ?: requirement.permission
            is InAnyEnvironment -> "${requirement.permission}[:<environment>]"
        }
    }
}
