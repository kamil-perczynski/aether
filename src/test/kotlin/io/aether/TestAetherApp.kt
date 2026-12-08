package io.aether

import io.aether.infra.AetherModule
import io.aether.infra.oidc.OidcProps
import io.github.ktor_batterypack.authz.KtorBatterypackAuthzModule
import io.github.ktor_batterypack.core.KtorBatterypackCoreModule
import io.github.ktor_batterypack.database.KtorBatterypackDatabaseModule
import io.github.ktor_batterypack.metrics.KtorBatterypackMetricsModule
import io.ktor.server.auth.oidc.OpenIdTestKeys
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Configuration
import org.koin.core.annotation.KoinApplication
import org.koin.core.annotation.Module
import org.koin.core.annotation.Singleton

@KoinApplication
object TestAetherApp

@Module(
    includes = [
        KtorBatterypackCoreModule::class,
        KtorBatterypackMetricsModule::class,
        KtorBatterypackDatabaseModule::class,
        KtorBatterypackAuthzModule::class,
        AetherModule::class,
    ]
)
@Configuration
@ComponentScan("io.aether")
class TestAetherModule {

    @OptIn(ExperimentalKtorApi::class)
    @Singleton
    fun openIdTestKeys(props: OidcProps): OpenIdTestKeys {
        return OpenIdTestKeys.rsa(issuer = props.issuer, audience = props.audience.first())
    }
}
