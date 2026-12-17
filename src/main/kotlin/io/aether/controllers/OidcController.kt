package io.aether.controllers

import io.aether.api.dto.MeDto
import io.aether.infra.oidc.IdpHttpClientException
import io.aether.infra.oidc.OidcAuthCookies
import io.aether.infra.oidc.OidcAuthScheme
import io.aether.infra.oidc.OidcIdpClient
import io.aether.infra.oidc.OidcProps
import io.aether.infra.oidc.OidcUserinfo
import io.aether.infra.oidc.AetherAuth
import io.aether.infra.oidc.buildLogoutUrl
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.path
import io.ktor.server.auth.authenticateWith
import io.ktor.server.auth.oidc.OidcProvider
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.util.url
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton

// Login and the callback are routes of the Ktor OIDC plugin: /oidc/<name>/login and /oidc/<name>/callback
@OptIn(ExperimentalKtorApi::class)
@Singleton
class OidcController(
    private val props: OidcProps,
    private val authCookies: OidcAuthCookies,
    private val authScheme: OidcAuthScheme,
    private val idpClient: OidcIdpClient,
    private val permissionChecker: PermissionChecker,
    private val oidcProvider: OidcProvider,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            get("/api/me") {
                val auth = call.principal
                val userinfo = idpClient.fetchUserinfo(authCookies.readAccessToken(call.request)!!)
                if (userinfo.sub != auth.id) {
                    throw IdpHttpClientException("Userinfo subject does not match the access token")
                }
                call.respond(toMeDto(auth, userinfo, permissionChecker.findPermissions(auth)))
            }
        }

        // The login page links here, so it doesn't depend on the provider name in the plugin's login route
        routing.get("/auth/sign-in") {
            call.respondRedirect("/oidc/${props.name}/login")
        }

        routing.get("/auth/sign-out") {
            val idToken = authCookies.readIdToken(call.request)
            authCookies.clear(call)
            val postLogoutRedirectUri = props.signOutRedirectUri ?: call.url {
                parameters.clear()
                path("oidc", props.name, "logout")
            }
            val endSessionEndpoint = oidcProvider.currentMetadata().endSessionEndpoint
            call.respondRedirect(buildLogoutUrl(props, endSessionEndpoint, idToken, postLogoutRedirectUri))
        }

        routing.get("/oidc/${props.name}/logout") {
            call.respondRedirect("/login.html?signed-out")
        }
    }
}

private fun toMeDto(auth: AetherAuth, userinfo: OidcUserinfo, permissions: Set<String>): MeDto {
    return MeDto(
        id = auth.id,
        username = userinfo.username,
        preferredUsername = userinfo.preferredUsername,
        name = userinfo.name,
        email = userinfo.email,
        groups = auth.groups.sorted(),
        permissions = permissions.sorted(),
    )
}
