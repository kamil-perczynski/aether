package io.aether.domain.evaluation

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class NormalizerTest {

    @Test
    fun `should hash like reference MurmurHash3 x86 32-bit`() {
        // when hashing the published reference inputs
        val empty = Murmur3.hash32(ByteArray(0), 0)
        val emptySeeded = Murmur3.hash32(ByteArray(0), 1)
        val hello = Murmur3.hash32("hello".toByteArray(), 0)
        val fox = Murmur3.hash32("The quick brown fox jumps over the lazy dog".toByteArray(), 0)

        // then the results match the reference implementation
        assertThat(empty).isEqualTo(0)
        assertThat(emptySeeded).isEqualTo(0x514e28b7)
        assertThat(hello).isEqualTo(0x248bfa47)
        assertThat(fox).isEqualTo(0x2e4ff723)
    }

    @Test
    fun `should bucket users like the Unleash SDKs`() {
        // when normalizing the ids used in the Unleash client test suites
        val first = Normalizer.strategyValue("123", "gr1")
        val second = Normalizer.strategyValue("999", "groupX")

        // then they land in the same buckets as in every Unleash SDK
        assertThat(first).isEqualTo(73)
        assertThat(second).isEqualTo(25)
    }

    @Test
    fun `should keep values within range`() {
        // when normalizing many ids
        val strategyValues = (1..2000).map { Normalizer.strategyValue("user-$it", "feature") }
        val variantValues = (1..2000).map { Normalizer.variantValue("user-$it", "feature", 1000) }

        // then they stay in 1..100 and 1..1000
        assertThat(strategyValues).allMatch { it in 1..100 }
        assertThat(variantValues).allMatch { it in 1..1000 }
    }
}
