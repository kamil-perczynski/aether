package io.aether.infra.oidc

import io.github.ktor_batterypack.authz.JwtAuthFactory
import io.ktor.server.auth.SimpleAuthenticationScheme
import io.ktor.server.auth.mapPrincipal
import io.ktor.server.auth.oidc.OidcProvider
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.serialization.json.JsonPrimitive
import org.koin.core.annotation.Singleton

@OptIn(ExperimentalKtorApi::class)
@Singleton
class OidcAuthScheme(oidcProvider: OidcProvider, jwtAuthFactory: JwtAuthFactory, props: OidcProps) {

    val jwt: SimpleAuthenticationScheme<AetherAuth> =
        oidcProvider.jwtBearer.mapPrincipal { token ->
            val auth = jwtAuthFactory.create(token)
            val username = (token.claims.payload[props.usernameClaim] as? JsonPrimitive)?.takeIf { it.isString }?.content
            AetherAuth(id = auth.id, groups = auth.groups, username = username)
        }
}
