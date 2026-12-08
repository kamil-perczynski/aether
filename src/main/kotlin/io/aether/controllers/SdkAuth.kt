package io.aether.controllers

import io.aether.domain.token.ApiToken
import io.aether.domain.token.ApiTokenRepo
import io.aether.domain.token.ApiTokenType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import org.koin.core.annotation.Singleton

/**
 * Unleash SDKs send the API token as the raw `Authorization` header value; a `Bearer` prefix is tolerated.
 */
@Singleton
class SdkAuth(private val apiTokenRepo: ApiTokenRepo) {

    /** Returns the token, or responds 401 and returns null. */
    suspend fun authenticate(call: ApplicationCall, type: ApiTokenType): ApiToken? {
        val secret = call.request.headers[HttpHeaders.Authorization]
            ?.removePrefix("Bearer ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val token = secret?.let { apiTokenRepo.findBySecret(it) }

        if (token == null || token.type != type) {
            call.respond(HttpStatusCode.Unauthorized, mapOf("message" to "A valid ${type.name.lowercase()} API token is required"))
            return null
        }
        return token
    }
}
