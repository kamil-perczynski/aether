package io.aether.controllers

import io.aether.domain.audit.Actor
import io.aether.infra.oidc.AetherAuth
import io.aether.infra.oidc.OidcAuthCookies
import io.aether.infra.oidc.OidcIdpClient
import io.ktor.server.application.ApplicationCall
import kotlinx.coroutines.CancellationException
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger(ActorResolver::class.java)

/** Names changes in the audit log the way the user menu names the user; userinfo is cached, so writes stay cheap. */
@Singleton
class ActorResolver(
    private val idpClient: OidcIdpClient,
    private val authCookies: OidcAuthCookies,
) {

    suspend fun resolve(call: ApplicationCall, auth: AetherAuth): Actor {
        val accessToken = authCookies.readAccessToken(call.request)
        val userinfo = try {
            accessToken?.let { idpClient.fetchUserinfo(it) }?.takeIf { it.sub == auth.id }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A change must not fail because the identity provider is slow; the token's claims still name the user
            log.warn("Couldn't read userinfo for the audit log: {}", e.message)
            null
        }
        val name = userinfo?.preferredUsername ?: userinfo?.email ?: auth.username ?: auth.id
        return Actor(id = auth.id, name = name)
    }
}
