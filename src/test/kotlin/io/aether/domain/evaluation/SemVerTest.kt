package io.aether.domain.evaluation

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SemVerTest {

    @Test
    fun `should order versions as semver org specifies`() {
        // given versions listed in ascending order in the semver specification
        val ordered = listOf(
            "1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta", "1.0.0-beta.2",
            "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0", "1.0.1", "1.1.0", "2.0.0",
        ).map { SemVer.parse(it)!! }

        // when sorting them in reverse
        val sorted = ordered.reversed().sorted()

        // then the specification order comes back
        assertThat(sorted).containsExactlyElementsOf(ordered)
    }

    @Test
    fun `should ignore build metadata and reject malformed versions`() {
        // when parsing versions with build metadata and malformed ones
        val withBuild = SemVer.parse("1.2.3+build.7")
        val malformed = listOf("1.2", "01.2.3", "v1.2.3", "1.2.3-", "latest").map { SemVer.parse(it) }

        // then build metadata doesn't matter and malformed versions don't parse
        assertThat(withBuild).isEqualTo(SemVer.parse("1.2.3"))
        assertThat(malformed).containsOnlyNulls()
    }
}
