package io.aether.domain.feature

import io.aether.domain.variantWrite
import io.github.ktor_batterypack.core.exception.ErrorCodeException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class VariantRulesTest {

    @Test
    fun `should spread what fixed variants leave over variable ones`() {
        // given a fixed 10% variant and three variable ones
        val commands = listOf(variantWrite("a"), variantWrite("fixed", weight = 100), variantWrite("b"), variantWrite("c"))

        // when building them
        val variants = VariantRules.build(commands, allowOverrides = true)

        // then 900 is split 300 each, in the original order
        assertThat(variants.map { it.name to it.weight }).containsExactly("a" to 300, "fixed" to 100, "b" to 300, "c" to 300)
    }

    @Test
    fun `should give the remainder to the first variable variants`() {
        val variants = VariantRules.build(listOf(variantWrite("a"), variantWrite("b"), variantWrite("c")), allowOverrides = true)

        assertThat(variants.map { it.weight }).containsExactly(334, 333, 333)
    }

    @Test
    fun `should use the first variant's stickiness for all`() {
        val variants = VariantRules.build(listOf(variantWrite("a", stickiness = "sessionId"), variantWrite("b")), allowOverrides = true)

        assertThat(variants.map { it.stickiness }).containsOnly("sessionId")
    }

    @Test
    fun `should reject variants Unleash would reject`() {
        val cases = listOf(
            listOf(variantWrite("a"), variantWrite("a")),
            listOf(variantWrite("a", weight = 600), variantWrite("b", weight = 300)),
            listOf(variantWrite("a", weight = 600), variantWrite("b", weight = 500), variantWrite("c")),
            listOf(variantWrite("a", payload = VariantPayload("json", "{oops"))),
            listOf(variantWrite("a", payload = VariantPayload("number", "ten"))),
            listOf(variantWrite("a", payload = VariantPayload("xml", "<a/>"))),
        )

        cases.forEach { commands ->
            val error = assertThrows<ErrorCodeException> { VariantRules.build(commands, allowOverrides = true) }
            assertThat(error.errorCode).isEqualTo(FeatureErrorCode.VARIANTS_INVALID)
        }
    }

    @Test
    fun `should give variable variants nothing when fixed ones take everything, like Unleash`() {
        val variants = VariantRules.build(listOf(variantWrite("parked"), variantWrite("all", weight = 1000)), allowOverrides = true)

        assertThat(variants.map { it.name to it.weight }).containsExactly("parked" to 0, "all" to 1000)
    }

    @Test
    fun `should reject overrides on strategy variants`() {
        val commands = listOf(variantWrite("a", overrides = listOf(VariantOverride("userId", listOf("u")))))

        assertThrows<ErrorCodeException> { VariantRules.build(commands, allowOverrides = false) }
    }
}
