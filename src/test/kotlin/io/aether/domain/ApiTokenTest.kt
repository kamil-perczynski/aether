package io.aether.domain

import io.aether.domain.token.ApiToken
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ApiTokenTest {

    @Test
    fun `should generate unique secrets in Unleash format`() {
        // when generating two secrets for the same environment
        val first = ApiToken.generateSecret("development")
        val second = ApiToken.generateSecret("development")

        // then both follow <project>:<environment>.<hex> and differ
        assertThat(first).matches("\\*:development\\.[0-9a-f]{56}")
        assertThat(second).matches("\\*:development\\.[0-9a-f]{56}")
        assertThat(first).isNotEqualTo(second)
    }
}
