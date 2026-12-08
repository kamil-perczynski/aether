package io.aether.controllers

import io.aether.domain.metrics.MetricsService
import io.aether.domain.token.ApiTokenType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import org.koin.core.annotation.Singleton
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** Register and metrics endpoints shared by the client and frontend APIs; the token decides the environment. */
@Singleton
class SdkMetricsEndpoints(
    private val sdkAuth: SdkAuth,
    private val metricsService: MetricsService,
    private val jsonMapper: JsonMapper,
) {

    suspend fun register(call: ApplicationCall, type: ApiTokenType) {
        val token = sdkAuth.authenticate(call, type) ?: return
        val registration = SdkMetricsPayloads.toRegistration(readBody(call), token.environment)
            ?: return badRequest(call, "A registration needs at least appName")
        metricsService.register(registration)
        call.respond(HttpStatusCode.Accepted)
    }

    suspend fun metrics(call: ApplicationCall, type: ApiTokenType) {
        val token = sdkAuth.authenticate(call, type) ?: return
        val report = SdkMetricsPayloads.toReport(readBody(call), token.environment)
            ?: return badRequest(call, "Metrics need appName and a bucket")
        metricsService.record(report)
        call.respond(HttpStatusCode.Accepted)
    }

    private suspend fun readBody(call: ApplicationCall): JsonNode? {
        val text = call.receiveText()
        if (text.isBlank()) {
            return null
        }
        return try {
            jsonMapper.readTree(text)
        } catch (_: JacksonException) {
            null
        }
    }

    private suspend fun badRequest(call: ApplicationCall, message: String) {
        call.respond(HttpStatusCode.BadRequest, mapOf("message" to message))
    }
}
