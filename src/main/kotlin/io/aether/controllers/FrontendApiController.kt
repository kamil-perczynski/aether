package io.aether.controllers

import io.aether.api.dto.FrontendToggleDto
import io.aether.api.dto.FrontendTogglesDto
import io.aether.api.dto.FrontendVariantDto
import io.aether.domain.feature.EvaluatedFeature
import io.aether.domain.feature.FeatureService
import io.aether.domain.token.ApiTokenType
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.options
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.koin.core.annotation.Singleton

@Singleton
class FrontendApiController(
    private val featureService: FeatureService,
    private val sdkAuth: SdkAuth,
) : KtorController {

    override fun register(routing: Routing) {
        routing.route("/api/frontend") {
            // Browser SDKs call this from other origins; scoped here so the admin API stays same-origin
            install(CORS) {
                anyHost()
                allowMethod(HttpMethod.Get)
                allowMethod(HttpMethod.Post)
                allowHeaders { true }
                allowNonSimpleContentTypes = true
                exposeHeader(HttpHeaders.ETag)
            }

            get { respondToggles(call) }
            // Frontend SDKs switch to POST when `usePOSTrequests` is set
            post { respondToggles(call) }
            options("{...}") { call.respond(HttpStatusCode.OK) }
            options { call.respond(HttpStatusCode.OK) }

            post("/client/register") {
                sdkAuth.authenticate(call, ApiTokenType.FRONTEND) ?: return@post
                call.respond(HttpStatusCode.Accepted)
            }

            post("/client/metrics") {
                sdkAuth.authenticate(call, ApiTokenType.FRONTEND) ?: return@post
                call.respond(HttpStatusCode.Accepted)
            }
        }
    }

    private suspend fun respondToggles(call: ApplicationCall) {
        val token = sdkAuth.authenticate(call, ApiTokenType.FRONTEND) ?: return
        val toggles = featureService.evaluateEnabled(token.environment).map(::toFrontendDto)
        call.respond(FrontendTogglesDto(toggles = toggles))
    }
}

private fun toFrontendDto(feature: EvaluatedFeature): FrontendToggleDto {
    return FrontendToggleDto(
        name = feature.name,
        enabled = feature.enabled,
        variant = FrontendVariantDto(
            name = feature.variant.name,
            enabled = feature.variant.enabled,
            featureEnabled = feature.enabled,
        ),
        impressionData = feature.impressionData,
    )
}
