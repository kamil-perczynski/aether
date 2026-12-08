package io.aether.controllers

import io.aether.api.dto.MeDto
import io.aether.infra.oidc.IdpHttpClientException
import io.aether.infra.oidc.OidcAuthCookies
import io.aether.infra.oidc.OidcAuthScheme
import io.aether.infra.oidc.OidcIdpClient
import io.aether.infra.oidc.OidcProps
import io.aether.infra.oidc.OidcUserinfo
import io.github.ktor_batterypack.authz.JwtAuth
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.server.auth.authenticateWith
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton

// Login and the callback are routes of the Ktor OIDC plugin: /oidc/cognito/login and /oidc/cognito/callback
@Singleton
class OidcController(
    private val props: OidcProps,
    private val authCookies: OidcAuthCookies,
    private val authScheme: OidcAuthScheme,
    private val idpClient: OidcIdpClient,
    private val permissionChecker: PermissionChecker,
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

        routing.get("/auth/sign-out") {
            authCookies.clear(call)
            // Without ending the hosted UI session, the next login would sign the same user in silently
            call.respondRedirect(cognitoLogoutUrl(props))
        }

        routing.get("/oidc/cognito/logout") {
            call.respondRedirect("/login.html?signed-out")
        }
    }
}

private fun toMeDto(auth: JwtAuth, userinfo: OidcUserinfo, permissions: Set<String>): MeDto {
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

private fun cognitoLogoutUrl(props: OidcProps): String {
    val url = URLBuilder(props.baseUrl)
    url.appendPathSegments("logout")
    url.parameters.append("client_id", props.clientId)
    url.parameters.append("logout_uri", props.signOutRedirectUri)
    return url.buildString()
}
