package io.aether

import com.fasterxml.jackson.annotation.JsonInclude
import io.aether.infra.AetherApp
import io.aether.infra.ConfigMap
import io.github.ktor_batterypack.core.config.loadConfig
import io.github.ktor_batterypack.core.configureKtorServer
import io.github.ktor_batterypack.database.testing.PostgresTestContainer
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.serialization.jackson3.jackson
import io.ktor.server.application.Application
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.runBlocking
import org.koin.dsl.module
import org.koin.plugin.module.dsl.withConfiguration
import tools.jackson.databind.DeserializationFeature
import tools.jackson.module.kotlin.KotlinModule

// The database is shared and never cleaned: every test creates its own uniquely named resources
open class AetherIT {

    companion object {
        private val container = PostgresTestContainer()

        // A real server rather than testApplication, so external clients such as the Unleash SDKs can connect
        private val server = embeddedServer(
            factory = Netty,
            environment = applicationEnvironment { config = MapApplicationConfig("app.profiles" to "test") },
            configure = { connector { port = 0 } },
            module = {
                configureKtorServer { ktorApp, koinApp, profiles ->
                    koinApp.modules(
                        module {
                            single { ktorApp }
                            single { loadConfig<ConfigMap>(profiles) }
                        }
                    )
                    koinApp.withConfiguration<AetherApp>()
                }
            },
        )

        internal val application: Application

        internal val baseUrl: String
        internal val httpClient: HttpClient

        init {
            container.start()

            System.setProperty("config.override.database.url", container.jdbcUrl)
            System.setProperty("config.override.database.user", container.username)
            System.setProperty("config.override.database.password", container.password)

            server.start(wait = false)
            application = server.application
            baseUrl = "http://localhost:${runBlocking { server.engine.resolvedConnectors().first().port }}"
            httpClient = HttpClient(CIO) {
                defaultRequest { url(baseUrl) }
                install(ContentNegotiation) {
                    jackson {
                        addModule(KotlinModule.Builder().build())
                        changeDefaultPropertyInclusion { it.withValueInclusion(JsonInclude.Include.NON_NULL) }
                        configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                    }
                }
            }
        }
    }
}
