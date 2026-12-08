package io.aether.infra.oidc

import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.ApplicationRequest
import org.koin.core.annotation.Singleton

@Singleton
class OidcAuthCookies(private val props: OidcProps) {

    fun writeAccessToken(call: ApplicationCall, accessToken: String, maxAgeSeconds: Long) {
        append(call, accessToken, maxAgeSeconds)
    }

    fun clear(call: ApplicationCall) {
        append(call, "", 0)
    }

    fun readAccessToken(request: ApplicationRequest): String? {
        return request.cookies[props.accessTokenCookieName]
    }

    private fun append(call: ApplicationCall, value: String, maxAgeSeconds: Long) {
        call.response.cookies.append(
            name = props.accessTokenCookieName,
            value = value,
            maxAge = maxAgeSeconds,
            secure = call.request.origin.scheme == "https",
            httpOnly = true,
            path = "/",
            extensions = mapOf("SameSite" to "Lax"),
        )
    }
}
