package io.aether.infra

import io.aether.domain.cache.CacheProps
import io.aether.domain.metrics.MetricsProps
import io.aether.infra.oidc.OidcProps
import io.aether.infra.oidc.OidcProviderFactory
import io.github.ktor_batterypack.authz.AuthzProps
import io.github.ktor_batterypack.authz.KtorBatterypackAuthzModule
import io.github.ktor_batterypack.core.KtorBatterypackCoreModule
import io.github.ktor_batterypack.core.di.BootstrapCallback
import io.github.ktor_batterypack.core.ktor.KtorProps
import io.github.ktor_batterypack.core.ktor.client.KtorHttpClientPlugin
import io.github.ktor_batterypack.database.DatabaseProps
import io.github.ktor_batterypack.database.KtorBatterypackDatabaseModule
import io.github.ktor_batterypack.database.flyway.FlywayMigrations
import io.github.ktor_batterypack.database.flyway.FlywayProps
import io.github.ktor_batterypack.metrics.KtorBatterypackMetricsModule
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.server.auth.oidc.OidcProvider
import io.ktor.utils.io.ExperimentalKtorApi
import org.jetbrains.exposed.v1.jdbc.Database
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Configuration
import org.koin.core.annotation.KoinApplication
import org.koin.core.annotation.Module
import org.koin.core.annotation.Named
import org.koin.core.annotation.Singleton
import javax.sql.DataSource

@KoinApplication(
    modules = [
        KtorBatterypackCoreModule::class,
        KtorBatterypackMetricsModule::class,
        KtorBatterypackDatabaseModule::class,
        KtorBatterypackAuthzModule::class,
        AetherModule::class,
    ]
)
object AetherApp

@Module
@ComponentScan("io.aether")
@Configuration
class AetherModule {

    @Singleton
    fun ktorProps(configMap: ConfigMap): KtorProps {
        return configMap.ktor
    }

    @Singleton
    fun databaseProps(configMap: ConfigMap): DatabaseProps {
        return configMap.database
    }

    @Singleton
    fun flywayProps(configMap: ConfigMap): FlywayProps {
        return configMap.flyway
    }

    @Singleton(binds = [BootstrapCallback::class])
    fun flywayMigrations(props: FlywayProps, dataSource: DataSource): FlywayMigrations {
        return FlywayMigrations(props, dataSource)
    }

    @Singleton
    fun authzProps(configMap: ConfigMap): AuthzProps {
        return configMap.authz
    }

    @Singleton
    fun oidcProps(configMap: ConfigMap): OidcProps {
        return configMap.oidc
    }

    @Singleton
    fun metricsProps(configMap: ConfigMap): MetricsProps {
        return configMap.metrics
    }

    @Singleton
    fun cacheProps(configMap: ConfigMap): CacheProps {
        return configMap.cache
    }

    // Not KtorHttpClientFactory: its header logging would log every userinfo call
    @Singleton
    @Named("oidc")
    fun oidcHttpClient(props: OidcProps, plugins: List<KtorHttpClientPlugin>): HttpClient {
        return HttpClient(Java) {
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = props.connectTimeoutMs
                requestTimeoutMillis = props.readTimeoutMs
            }
            defaultRequest {
                url(props.baseUrl)
            }
            for (plugin in plugins) {
                plugin.register(this)
            }
        }
    }

    @OptIn(ExperimentalKtorApi::class)
    @Singleton
    fun oidcProvider(oidcProviderFactory: OidcProviderFactory): OidcProvider {
        return oidcProviderFactory.create()
    }

    @Singleton
    fun database(dataSource: DataSource): Database {
        return Database.connect(dataSource)
    }
}
