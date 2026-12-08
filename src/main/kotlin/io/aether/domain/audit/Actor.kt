package io.aether.domain.audit

/** Who made a change: the access token's subject and a readable name for the audit log. */
data class Actor(
    val id: String,
    val name: String,
)
