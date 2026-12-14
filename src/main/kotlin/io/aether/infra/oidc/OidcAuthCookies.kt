package io.aether.infra.oidc

import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.ApplicationRequest
import org.koin.core.annotation.Singleton

// The ID token is only the logout id_token_hint, so the browser sends it to the sign-out route alone
private const val ID_TOKEN_COOKIE_PATH = "/auth/sign-out"

@Singleton
class OidcAuthCookies(private val props: OidcProps) {

    fun writeTokens(call: ApplicationCall, accessToken: String, idToken: String, maxAgeSeconds: Long) {
        append(call, props.accessTokenCookieName, accessToken, maxAgeSeconds, "/")
        append(call, props.idTokenCookieName, idToken, maxAgeSeconds, ID_TOKEN_COOKIE_PATH)
    }

    fun clear(call: ApplicationCall) {
        append(call, props.accessTokenCookieName, "", 0, "/")
        append(call, props.idTokenCookieName, "", 0, ID_TOKEN_COOKIE_PATH)
    }

    fun readAccessToken(request: ApplicationRequest): String? {
        return request.cookies[props.accessTokenCookieName]
    }

    fun readIdToken(request: ApplicationRequest): String? {
        return request.cookies[props.idTokenCookieName]
    }

    private fun append(call: ApplicationCall, name: String, value: String, maxAgeSeconds: Long, path: String) {
        call.response.cookies.append(
            name = name,
            value = value,
            maxAge = maxAgeSeconds,
            secure = call.request.origin.scheme == "https",
            httpOnly = true,
            path = path,
            extensions = mapOf("SameSite" to "Lax"),
        )
    }
}
