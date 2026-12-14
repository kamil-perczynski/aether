package io.aether

import com.fasterxml.jackson.annotation.JsonInclude
import io.aether.infra.oidc.FakeIdp
import io.aether.infra.ConfigMap
import io.github.ktor_batterypack.core.config.loadConfig
import io.github.ktor_batterypack.core.configureKtorServer
import io.github.ktor_batterypack.database.testing.PostgresTestContainer
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.cookie
import io.ktor.serialization.jackson3.jackson
import io.ktor.server.application.Application
import io.ktor.server.auth.oidc.OpenIdTestKeys
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.coroutines.runBlocking
import org.koin.ktor.plugin.koin
import org.koin.dsl.module
import org.koin.plugin.module.dsl.withConfiguration
import tools.jackson.databind.DeserializationFeature
import tools.jackson.module.kotlin.KotlinModule

const val ADMINS = "admins"
const val EDITORS = "editors"
const val READERS = "readers"
const val DEVELOPERS = "developers"

// The database is shared and never cleaned: every test creates its own uniquely named resources
@OptIn(ExperimentalKtorApi::class)
open class AetherIT {

    fun accessToken(vararg groups: String): String {
        return accessTokenFor("test-user", *groups)
    }

    fun accessTokenFor(subject: String, vararg groups: String): String {
        return openIdTestKeys.accessToken {
            this.subject = subject
            claim("cognito:groups", groups.toList())
        }
    }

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
                    koinApp.withConfiguration<TestAetherApp>()
                }
            },
        )

        internal val application: Application
        internal val fakeIdp = FakeIdp()

        internal val baseUrl: String
        internal val openIdTestKeys: OpenIdTestKeys

        // Signed in as an admin; AuthorizationIT covers the other groups and anonymous calls
        internal val httpClient: HttpClient
        internal val anonymousHttpClient: HttpClient

        init {
            container.start()

            System.setProperty("config.override.database.url", container.jdbcUrl)
            System.setProperty("config.override.database.user", container.username)
            System.setProperty("config.override.database.password", container.password)

            fakeIdp.start()
            System.setProperty("config.override.oidc.logoutUrl", "${fakeIdp.url}/logout")

            server.start(wait = false)
            application = server.application
            baseUrl = "http://localhost:${runBlocking { server.engine.resolvedConnectors().first().port }}"
            openIdTestKeys = application.koin().get()
            val adminToken = openIdTestKeys.accessToken {
                subject = "test-admin"
                claim("cognito:groups", listOf(ADMINS))
                claim("username", "admin")
            }
            httpClient = testHttpClient(baseUrl, adminToken)
            anonymousHttpClient = testHttpClient(baseUrl, null)
        }
    }
}

private fun testHttpClient(baseUrl: String, accessToken: String?): HttpClient {
    return HttpClient(CIO) {
        followRedirects = false
        defaultRequest {
            url(baseUrl)
            if (accessToken != null) {
                cookie("access_token", accessToken)
            }
        }
        install(ContentNegotiation) {
            jackson {
                addModule(KotlinModule.Builder().build())
                changeDefaultPropertyInclusion { it.withValueInclusion(JsonInclude.Include.NON_NULL) }
                configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            }
        }
    }
}
