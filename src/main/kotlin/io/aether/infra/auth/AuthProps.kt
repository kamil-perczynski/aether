package io.aether.infra.auth

import com.fasterxml.jackson.annotation.JsonPropertyDescription

data class AuthProps(
    @JsonPropertyDescription("HS256 signing secret for access tokens")
    val secret: String,
    @JsonPropertyDescription("Expected 'iss' claim")
    val issuer: String = "aether",
    @JsonPropertyDescription("Expected 'aud' claim")
    val audience: String = "aether-api",
    @JsonPropertyDescription("Mounts POST /api/dev/token. Local development only")
    val devTokens: Boolean = false,
)
