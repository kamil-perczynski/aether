package io.aether.controllers

import io.aether.domain.cache.CacheService
import io.aether.infra.oidc.OidcAuthScheme
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticateWith
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.post
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton

@Singleton
class CacheController(
    private val cacheService: CacheService,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
    private val actors: ActorResolver,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            post("/api/admin/caches/clear") {
                permissionChecker.checkPermission(call.principal, CACHE_CLEAR)
                cacheService.clearAll(actors.resolve(call, call.principal))
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
