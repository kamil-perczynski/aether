package io.aether.infra

import io.aether.domain.cache.CacheProps
import io.aether.domain.metrics.MetricsProps
import io.aether.infra.oidc.OidcProps
import io.github.ktor_batterypack.authz.AuthzProps
import io.github.ktor_batterypack.core.ktor.KtorProps
import io.github.ktor_batterypack.database.DatabaseProps
import io.github.ktor_batterypack.database.flyway.FlywayProps

data class ConfigMap(
    val ktor: KtorProps = KtorProps(),
    val database: DatabaseProps = DatabaseProps(),
    val flyway: FlywayProps = FlywayProps(),
    val authz: AuthzProps = AuthzProps(),
    val oidc: OidcProps,
    val metrics: MetricsProps = MetricsProps(),
    val cache: CacheProps = CacheProps(),
)
