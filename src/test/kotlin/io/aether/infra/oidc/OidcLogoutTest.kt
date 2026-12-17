package io.aether.infra.oidc

import io.ktor.http.Url
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class OidcLogoutTest {

    private val cognito = OidcProps(
        issuer = "https://cognito-idp.eu-north-1.amazonaws.com/pool",
        clientId = "cognito-client",
        clientSecret = "secret",
        logoutStyle = OidcLogoutStyle.COGNITO,
        logoutUrl = "https://pool.auth.eu-north-1.amazoncognito.com/logout",
    )

    private val authentik = OidcProps(
        name = "authentik",
        issuer = "https://id.example.test/application/o/aether/",
        clientId = "aether",
        clientSecret = "secret",
        logoutStyle = OidcLogoutStyle.END_SESSION,
    )

    private val endSession = "https://id.example.test/application/o/aether/end-session/"

    @Test
    fun `should log out of the Cognito hosted UI with client id and logout uri`() {
        // when building the logout of a Cognito user
        val url = Url(buildLogoutUrl(cognito, null, "id-token", "https://aether.test/oidc/cognito/logout"))

        // then it is the hosted UI logout, which takes no ID token
        assertThat(url.toString()).startsWith("https://pool.auth.eu-north-1.amazoncognito.com/logout?")
        assertThat(url.parameters.names()).containsExactlyInAnyOrder("client_id", "logout_uri")
        assertThat(url.parameters["client_id"]).isEqualTo("cognito-client")
        assertThat(url.parameters["logout_uri"]).isEqualTo("https://aether.test/oidc/cognito/logout")
    }

    @Test
    fun `should end the session with the ID token hint and post logout redirect`() {
        // when building the logout of a user whose ID token is known
        val url = Url(buildLogoutUrl(authentik, endSession, "id-token", "https://aether.test/oidc/authentik/logout"))

        // then the provider can redirect back, since it gets the hint it requires for that
        assertThat(url.toString()).startsWith("$endSession?")
        assertThat(url.parameters["client_id"]).isEqualTo("aether")
        assertThat(url.parameters["id_token_hint"]).isEqualTo("id-token")
        assertThat(url.parameters["post_logout_redirect_uri"]).isEqualTo("https://aether.test/oidc/authentik/logout")
    }

    @Test
    fun `should end the session without a redirect when the ID token is unknown`() {
        // when building the logout without an ID token, e.g. its cookie expired
        val url = Url(buildLogoutUrl(authentik, endSession, null, "https://aether.test/oidc/authentik/logout"))

        // then the provider shows its own signed-out page rather than rejecting the redirect
        assertThat(url.parameters.names()).containsExactly("client_id")
    }

    @Test
    fun `should fail when the provider publishes no end session endpoint`() {
        assertThatThrownBy { buildLogoutUrl(authentik, null, "id-token", "https://aether.test/oidc/authentik/logout") }
            .hasMessageContaining("end_session_endpoint")
    }

    @Test
    fun `should require the logout url for Cognito`() {
        assertThatThrownBy { cognito.copy(logoutUrl = null) }
            .hasMessageContaining("oidc.logoutUrl")
    }
}
