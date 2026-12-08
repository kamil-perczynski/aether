package io.aether.infra.oidc

import com.fasterxml.jackson.annotation.JsonPropertyDescription

data class OidcProps(
    @param:JsonPropertyDescription("OIDC issuer; discovery is read from <issuer>/.well-known/openid-configuration")
    val issuer: String,
    @param:JsonPropertyDescription("Base URL of the Cognito hosted UI: userinfo and the logout redirect")
    val baseUrl: String,
    @param:JsonPropertyDescription("OAuth app client id")
    val clientId: String,
    @param:JsonPropertyDescription("OAuth app client secret")
    val clientSecret: String,
    @param:JsonPropertyDescription("Resource indicators; Cognito puts them in the access token aud claim")
    val audience: List<String> = emptyList(),
    @param:JsonPropertyDescription("Where Cognito sends the browser after logout; must be a registered sign-out URL")
    val signOutRedirectUri: String = "http://localhost:8080/oidc/cognito/logout",
    @param:JsonPropertyDescription("Key encrypting the OAuth state cookie; random per process when unset")
    val stateEncryptionKey: String? = null,
    @param:JsonPropertyDescription("Cookie holding the access token")
    val accessTokenCookieName: String = "access_token",
    @param:JsonPropertyDescription("Connect timeout for calls to the identity provider")
    val connectTimeoutMs: Long = 250L,
    @param:JsonPropertyDescription("Read timeout for calls to the identity provider")
    val readTimeoutMs: Long = 1000L,
    @param:JsonPropertyDescription("How long a userinfo response is reused for the same access token")
    val userinfoCacheTtlMs: Long = 15000L,
)
