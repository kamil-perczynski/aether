package io.aether.infra.oidc

import io.ktor.http.URLBuilder

/**
 * Where /auth/sign-out sends the browser to end the identity provider session; without that, the next login would
 * sign the same user in silently.
 */
fun buildLogoutUrl(
    props: OidcProps,
    endSessionEndpoint: String?,
    idToken: String?,
    postLogoutRedirectUri: String,
): String {
    return when (props.logoutStyle) {
        OidcLogoutStyle.COGNITO -> {
            val url = URLBuilder(props.logoutUrl!!)
            url.parameters.append("client_id", props.clientId)
            url.parameters.append("logout_uri", postLogoutRedirectUri)
            url.buildString()
        }

        OidcLogoutStyle.END_SESSION -> {
            val endpoint = requireNotNull(endSessionEndpoint) {
                "Identity provider ${props.name} publishes no end_session_endpoint"
            }
            val url = URLBuilder(endpoint)
            url.parameters.append("client_id", props.clientId)
            // Providers reject post_logout_redirect_uri without the hint (authentik does), so without an ID token
            // the provider shows its own signed-out page
            if (!idToken.isNullOrBlank()) {
                url.parameters.append("id_token_hint", idToken)
                url.parameters.append("post_logout_redirect_uri", postLogoutRedirectUri)
            }
            url.buildString()
        }
    }
}
