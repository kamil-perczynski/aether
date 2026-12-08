package io.aether

import io.aether.infra.AetherApp
import io.aether.infra.ConfigMap
import io.github.ktor_batterypack.core.config.loadConfig
import io.github.ktor_batterypack.core.configureKtorServer
import io.github.ktor_batterypack.metrics.reflect.enableTimedMethodsSampling
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.http.content.staticResources
import io.ktor.server.routing.routing
import io.ktor.server.webjars.Webjars
import org.koin.dsl.module
import org.koin.plugin.module.dsl.withConfiguration

fun Application.configureServer() {
    configureKtorServer { ktorApp, koinApp, profiles ->
        koinApp.modules(
            module {
                single { loadConfig<ConfigMap>(profiles) }
                single { ktorApp }
            }
        )
        koinApp.withConfiguration<AetherApp>()
        enableTimedMethodsSampling(koinApp)

        // Swagger UI at /swagger-ui.html, spec at /schema/api.yaml
        install(Webjars)
        routing {
            staticResources(remotePath = "/", basePackage = "static")
        }
    }
}
