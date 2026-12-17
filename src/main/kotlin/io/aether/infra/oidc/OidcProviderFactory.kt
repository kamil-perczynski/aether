package io.aether.infra.oidc

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.oidc.Oidc
import io.ktor.server.auth.oidc.OidcProvider
import io.ktor.server.auth.oidc.OidcStateEncryptionKey
import io.ktor.server.auth.oidc.OidcToken
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.response.respondRedirect
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.coroutines.runBlocking
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.Duration
import kotlin.time.toJavaInstant

private val log = LoggerFactory.getLogger(OidcProviderFactory::class.java)

@OptIn(ExperimentalKtorApi::class)
@Singleton
class OidcProviderFactory(
    private val props: OidcProps,
    private val authCookies: OidcAuthCookies,
    private val app: Application,
    private val customizer: OidcProviderCustomizer?,
) {

    // Registration runs discovery, which is suspend; this happens once while the server starts
    fun create(): OidcProvider {
        // Behind a TLS-terminating proxy the callback URL and the cookie's Secure flag come from the forwarded scheme
        app.install(XForwardedHeaders)
        return runBlocking {
            app.install(Oidc).identityProvider(props.name) {
                issuer = props.issuer

                bearer {
                    audience = props.audience.toSet()
                    tokenExtractor = { call.request.cookies[props.accessTokenCookieName] }
                }

                oauth {
                    clientId = props.clientId
                    clientSecret = props.clientSecret
                    scopes = props.scopes
                    resourceIndicators = props.resourceIndicators
                    stateEncryptionKey = props.stateEncryptionKey
                        ?.takeIf { it.isNotBlank() }
                        ?.let { OidcStateEncryptionKey.of(it.toByteArray()) }
                    // The access token cookie is the session; the bearer scheme verifies it on every request
                    disableSessions()

                    onAuthenticated { token ->
                        log.info("User {} signed in", token.claims.subject)
                        authCookies.writeTokens(call, token.accessToken, token.value, toMaxAge(token))
                        call.respondRedirect("/")
                    }
                }

                customizer?.customize(this)
            }
        }
    }
}

// Cognito (by default) and authentik issue the ID and access tokens together with the same lifetime
@OptIn(ExperimentalKtorApi::class)
private fun toMaxAge(token: OidcToken.Id): Long {
    val issuedAt = token.claims.issuedAt!!.toJavaInstant()
    val expiresAt = token.claims.expiresAt!!.toJavaInstant()
    return Duration.between(issuedAt, expiresAt).seconds
}
