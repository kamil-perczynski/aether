package io.aether.infra

import io.aether.infra.auth.AuthProps
import io.github.ktor_batterypack.authz.AuthzProps
import io.github.ktor_batterypack.authz.KtorBatterypackAuthzModule
import io.github.ktor_batterypack.core.KtorBatterypackCoreModule
import io.github.ktor_batterypack.core.di.BootstrapCallback
import io.github.ktor_batterypack.core.ktor.KtorProps
import io.github.ktor_batterypack.database.DatabaseProps
import io.github.ktor_batterypack.database.KtorBatterypackDatabaseModule
import io.github.ktor_batterypack.database.flyway.FlywayMigrations
import io.github.ktor_batterypack.database.flyway.FlywayProps
import io.github.ktor_batterypack.metrics.KtorBatterypackMetricsModule
import org.jetbrains.exposed.v1.jdbc.Database
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Configuration
import org.koin.core.annotation.KoinApplication
import org.koin.core.annotation.Module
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
    fun ktorProps(configMap: ConfigMap): KtorProps = configMap.ktor

    @Singleton
    fun databaseProps(configMap: ConfigMap): DatabaseProps = configMap.database

    @Singleton
    fun flywayProps(configMap: ConfigMap): FlywayProps = configMap.flyway

    @Singleton(binds = [BootstrapCallback::class])
    fun flywayMigrations(props: FlywayProps, dataSource: DataSource): FlywayMigrations =
        FlywayMigrations(props, dataSource)

    @Singleton
    fun authProps(configMap: ConfigMap): AuthProps = configMap.auth

    @Singleton
    fun authzProps(configMap: ConfigMap): AuthzProps = configMap.authz

    @Singleton
    fun database(dataSource: DataSource): Database = Database.connect(dataSource)
}
