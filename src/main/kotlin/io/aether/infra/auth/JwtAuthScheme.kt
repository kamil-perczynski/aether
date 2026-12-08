package io.aether.infra.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.github.ktor_batterypack.authz.AuthzProps
import io.github.ktor_batterypack.authz.JwtAuth
import io.ktor.server.auth.AuthenticationScheme
import io.ktor.server.auth.jwt.jwt
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton
import java.time.Instant

/**
 * Verifies HS256 bearer tokens and maps their claims to a [JwtAuth] for the authz battery.
 */
@OptIn(ExperimentalKtorApi::class)
@Singleton
class JwtAuthScheme(private val authProps: AuthProps, private val authzProps: AuthzProps) {

    private val algorithm = Algorithm.HMAC256(authProps.secret)

    val jwt: AuthenticationScheme<JwtAuth, Unit> = jwt("jwt") {
        realm = "aether"
        verifier(
            JWT.require(algorithm)
                .withIssuer(authProps.issuer)
                .withAudience(authProps.audience)
                .build()
        )
        validate { credential ->
            val id = credential.payload.getClaim(authzProps.jwt.idClaim).asString()
                ?: return@validate null
            val groups = credential.payload.getClaim(authzProps.jwt.groupsClaim).asList(String::class.java)
                ?.toSet()
                .orEmpty()
            JwtAuth(id, groups)
        }
    }

    fun issue(userId: String, groups: List<String>, ttlSeconds: Long = 3600): String =
        JWT.create()
            .withIssuer(authProps.issuer)
            .withAudience(authProps.audience)
            .withClaim(authzProps.jwt.idClaim, userId)
            .withClaim(authzProps.jwt.groupsClaim, groups)
            .withExpiresAt(Instant.now().plusSeconds(ttlSeconds))
            .sign(algorithm)
}
