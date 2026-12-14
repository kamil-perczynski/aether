package io.aether.infra.oidc

import com.fasterxml.jackson.annotation.JsonPropertyDescription

data class OidcProps(
    @param:JsonPropertyDescription("Identity provider name in the routes /oidc/<name>/login, /oidc/<name>/callback and /oidc/<name>/logout")
    val name: String = "cognito",
    @param:JsonPropertyDescription("OIDC issuer; discovery (including the userinfo endpoint) is read from <issuer>/.well-known/openid-configuration")
    val issuer: String,
    @param:JsonPropertyDescription("OAuth app client id")
    val clientId: String,
    @param:JsonPropertyDescription("OAuth app client secret")
    val clientSecret: String,
    @param:JsonPropertyDescription("Scopes requested at login; must include openid")
    val scopes: List<String> = listOf("openid", "profile", "email"),
    @param:JsonPropertyDescription("Accepted aud values of the access token")
    val audience: List<String> = emptyList(),
    @param:JsonPropertyDescription("Resource indicators sent at login; Cognito puts them in the access token aud claim")
    val resourceIndicators: List<String> = emptyList(),
    @param:JsonPropertyDescription("Access token claim the audit log names the user by when userinfo is unavailable")
    val usernameClaim: String = "username",
    @param:JsonPropertyDescription("How sign-out ends the identity provider session: COGNITO (hosted UI /logout) or END_SESSION (OIDC RP-initiated logout)")
    val logoutStyle: OidcLogoutStyle = OidcLogoutStyle.END_SESSION,
    @param:JsonPropertyDescription("Hosted UI logout endpoint (<hosted UI>/logout), required for and used only by COGNITO; END_SESSION uses the discovered end_session_endpoint")
    val logoutUrl: String? = null,
    @param:JsonPropertyDescription("Where the identity provider sends the browser after logout; must be registered. Defaults to /oidc/<name>/logout on the host the browser used")
    val signOutRedirectUri: String? = null,
    @param:JsonPropertyDescription("Key encrypting the OAuth state cookie; random per process when unset")
    val stateEncryptionKey: String? = null,
    @param:JsonPropertyDescription("Cookie holding the access token")
    val accessTokenCookieName: String = "access_token",
    @param:JsonPropertyDescription("Cookie holding the ID token, sent only to /auth/sign-out as the logout id_token_hint")
    val idTokenCookieName: String = "id_token",
    @param:JsonPropertyDescription("Connect timeout for calls to the identity provider")
    val connectTimeoutMs: Long = 250L,
    @param:JsonPropertyDescription("Read timeout for calls to the identity provider")
    val readTimeoutMs: Long = 1000L,
    @param:JsonPropertyDescription("How long a userinfo response is reused for the same access token")
    val userinfoCacheTtlMs: Long = 15000L,
) {
    init {
        require(logoutStyle != OidcLogoutStyle.COGNITO || !logoutUrl.isNullOrBlank()) {
            "oidc.logoutUrl is required with logoutStyle COGNITO"
        }
    }
}

enum class OidcLogoutStyle {
    // GET <logoutUrl>?client_id=…&logout_uri=…; Cognito publishes no end_session_endpoint
    COGNITO,

    // OIDC RP-initiated logout: GET <end_session_endpoint>?id_token_hint=…&client_id=…&post_logout_redirect_uri=…
    END_SESSION,
}
