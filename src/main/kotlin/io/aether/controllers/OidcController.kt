package io.aether.controllers

import io.aether.infra.oidc.OidcAuthCookies
import io.aether.infra.oidc.OidcProps
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import org.koin.core.annotation.Singleton

// Login and the callback are routes of the Ktor OIDC plugin: /oidc/cognito/login and /oidc/cognito/callback
@Singleton
class OidcController(
    private val props: OidcProps,
    private val authCookies: OidcAuthCookies,
) : KtorController {

    override fun register(routing: Routing) {
        routing.get("/auth/sign-out") {
            authCookies.clear(call)
            // Without ending the hosted UI session, the next login would sign the same user in silently
            call.respondRedirect(cognitoLogoutUrl(props))
        }

        routing.get("/oidc/cognito/logout") {
            call.respondRedirect("/")
        }
    }
}

private fun cognitoLogoutUrl(props: OidcProps): String {
    val url = URLBuilder(props.baseUrl)
    url.appendPathSegments("logout")
    url.parameters.append("client_id", props.clientId)
    url.parameters.append("logout_uri", props.signOutRedirectUri)
    return url.buildString()
}
