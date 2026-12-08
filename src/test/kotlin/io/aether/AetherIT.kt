package io.aether

import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureCreate
import io.aether.domain.feature.FeatureRepo
import io.aether.domain.token.ApiTokenCreate
import io.aether.domain.token.ApiTokenRepo
import io.aether.domain.token.ApiTokenType
import io.aether.infra.AetherApp
import io.aether.infra.ConfigMap
import io.github.ktor_batterypack.core.config.loadConfig
import io.github.ktor_batterypack.core.configureKtorServer
import io.github.ktor_batterypack.database.testing.PostgresTestContainer
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.runBlocking
import org.koin.dsl.module
import org.koin.ktor.plugin.koin
import org.koin.plugin.module.dsl.withConfiguration
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/**
 * Boots the whole application once on a random port against a Postgres container. The database is shared and never
 * cleaned: every test creates its own uniquely named resources and asserts only on those.
 */
open class AetherIT {

    protected val featureRepo: FeatureRepo = server.application.koin().get()
    protected val apiTokenRepo: ApiTokenRepo = server.application.koin().get()
    private val jsonMapper: JsonMapper = server.application.koin().get()

    protected fun uniqueName(prefix: String): String = "$prefix-${UUID.randomUUID().toString().take(8)}"

    protected fun createFeature(name: String, vararg enabledIn: String): Feature = runBlocking {
        featureRepo.create(FeatureCreate(name = name, description = null, type = "release"))
        enabledIn.forEach { featureRepo.setEnabled(name, it, true) }
        featureRepo.find(name)!!
    }

    protected fun createToken(type: ApiTokenType, environment: String): String = runBlocking {
        apiTokenRepo.create(ApiTokenCreate(name = uniqueName("token"), type = type, environment = environment)).secret
    }

    protected suspend fun json(response: HttpResponse): JsonNode = jsonMapper.readTree(response.bodyAsText())

    companion object {
        private val container = PostgresTestContainer()

        internal val server = embeddedServer(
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

        /** Real HTTP, so external clients such as the Unleash SDKs can connect. */
        internal val baseUrl: String
        internal val httpClient: HttpClient

        init {
            container.start()

            System.setProperty("config.override.database.url", container.jdbcUrl)
            System.setProperty("config.override.database.user", container.username)
            System.setProperty("config.override.database.password", container.password)

            server.start(wait = false)
            val port = runBlocking { server.engine.resolvedConnectors().first().port }
            baseUrl = "http://localhost:$port"
            httpClient = HttpClient(CIO) {
                defaultRequest { url(baseUrl) }
            }
        }
    }
}
