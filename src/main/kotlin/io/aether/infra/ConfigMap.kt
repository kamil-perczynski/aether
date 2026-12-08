package io.aether.infra

import io.aether.infra.auth.AuthProps
import io.github.ktor_batterypack.authz.AuthzProps
import io.github.ktor_batterypack.core.ktor.KtorProps
import io.github.ktor_batterypack.database.DatabaseProps
import io.github.ktor_batterypack.database.flyway.FlywayProps

data class ConfigMap(
    val ktor: KtorProps = KtorProps(),
    val database: DatabaseProps = DatabaseProps(),
    val flyway: FlywayProps = FlywayProps(),
    val auth: AuthProps,
    val authz: AuthzProps = AuthzProps(),
)
