package io.aether.infra.oidc

import io.ktor.server.auth.oidc.OidcProviderConfig
import io.ktor.utils.io.ExperimentalKtorApi

// Lets tests swap discovery and signing keys for local ones
@OptIn(ExperimentalKtorApi::class)
fun interface OidcProviderCustomizer {
    fun customize(config: OidcProviderConfig)
}
