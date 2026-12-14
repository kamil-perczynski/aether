package io.aether.infra

import io.aether.infra.oidc.OidcLogoutStyle
import io.github.ktor_batterypack.core.config.loadConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class AuthentikProfileTest {

    @Test
    fun `should sign in through the local authentik with the authentik-local profile`() {
        // when loading the config the way docker-compose.authentik.yaml runs Aether
        val config = loadConfig<ConfigMap>(listOf("local", "authentik", "authentik-local"), includeSystemProperties = false)

        // then the local authentik replaces the issuer and secret, and the rest comes from the authentik profile
        with(config.oidc) {
            assertThat(name).isEqualTo("authentik")
            assertThat(issuer).isEqualTo("http://authentik.localhost:9000/application/o/aether/")
            assertThat(clientId).isEqualTo("aether")
            assertThat(clientSecret).isEqualTo("aether-local-secret")
            assertThat(audience).containsExactly("aether")
            assertThat(logoutStyle).isEqualTo(OidcLogoutStyle.END_SESSION)
        }
        assertThat(config.authz.jwt.groupsClaim).isEqualTo("roles")
    }

    @Test
    fun `should sign in through authentik with the authentik profile`() {
        // when loading the config with the authentik profile
        val config = loadConfig<ConfigMap>(listOf("authentik"), includeSystemProperties = false)

        // then every Cognito setting is replaced, signing in through the local authentik
        with(config.oidc) {
            assertThat(name).isEqualTo("authentik")
            assertThat(issuer).isEqualTo("http://authentik.localhost:9000/application/o/aether/")
            assertThat(clientId).isEqualTo("aether")
            assertThat(clientSecret).isEqualTo("aether-local-secret")
            assertThat(scopes).containsExactly("openid", "profile", "email", "roles")
            assertThat(audience).containsExactly("aether")
            assertThat(resourceIndicators).isEmpty()
            assertThat(usernameClaim).isEqualTo("preferred_username")
            assertThat(logoutStyle).isEqualTo(OidcLogoutStyle.END_SESSION)
        }
        // and the authentik roles grant what the matching Cognito groups do
        assertThat(config.authz.jwt.groupsClaim).isEqualTo("roles")
        val groups = config.authz.groups
        listOf("reader" to "readers", "developer" to "developers", "editor" to "editors", "admin" to "admins")
            .forEach { (role, group) ->
                assertThat(groups["aether:$role"]).isNotNull().isEqualTo(groups[group])
            }
    }
}
