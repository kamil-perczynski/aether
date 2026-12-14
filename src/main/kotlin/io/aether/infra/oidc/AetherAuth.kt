package io.aether.infra.oidc

import io.github.ktor_batterypack.authz.Auth

/** The signed-in user: subject and groups for permission checks, plus the name the audit log shows. */
data class AetherAuth(
    override val id: String,
    override val groups: Set<String>,
    // The access token claim named by oidc.usernameClaim; null for tokens without it
    val username: String?,
) : Auth
