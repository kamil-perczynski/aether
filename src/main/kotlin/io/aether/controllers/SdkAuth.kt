package io.aether.controllers

import io.aether.domain.token.ApiToken
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import org.koin.core.annotation.Singleton

@Singleton
class SdkAuth(private val apiTokenService: ApiTokenService) {

    /** Responds 401 itself and returns null when the token is missing or invalid. */
    suspend fun authenticate(call: ApplicationCall, type: ApiTokenType): ApiToken? {
        // Unleash SDKs send the raw token as the header value; some setups add a Bearer prefix
        val secret = call.request.headers[HttpHeaders.Authorization]
            ?.removePrefix("Bearer ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val token = secret?.let { apiTokenService.authenticate(it, type) }

        if (token == null) {
            call.respond(HttpStatusCode.Unauthorized, mapOf("message" to "A valid ${type.name.lowercase()} API token is required"))
            return null
        }
        return token
    }
}
