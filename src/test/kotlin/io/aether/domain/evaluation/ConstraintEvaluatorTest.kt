package io.aether.domain.evaluation

import io.aether.domain.constraint
import io.aether.domain.feature.ConstraintOperator
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ConstraintEvaluatorTest {

    private val context = EvaluationContext(
        userId = "user-1",
        appName = "checkout",
        currentTime = "2026-12-08T12:00:00Z",
        properties = mapOf("country" to "PL", "plan" to "Enterprise", "age" to "42", "version" to "2.3.0-beta.1"),
    )

    @Test
    fun `should match IN and NOT_IN against standard fields and properties`() {
        assertThat(matches(constraint("userId", ConstraintOperator.IN, listOf("user-1", "user-2")))).isTrue()
        assertThat(matches(constraint("country", ConstraintOperator.IN, listOf(" PL ")))).isTrue()
        assertThat(matches(constraint("country", ConstraintOperator.IN, listOf("pl")))).isFalse()
        assertThat(matches(constraint("country", ConstraintOperator.NOT_IN, listOf("DE")))).isTrue()
        // A missing field is never in the list
        assertThat(matches(constraint("region", ConstraintOperator.IN, listOf("eu")))).isFalse()
        assertThat(matches(constraint("region", ConstraintOperator.NOT_IN, listOf("eu")))).isTrue()
    }

    @Test
    fun `should match string operators with optional case insensitivity`() {
        assertThat(matches(constraint("plan", ConstraintOperator.STR_STARTS_WITH, listOf("Enter")))).isTrue()
        assertThat(matches(constraint("plan", ConstraintOperator.STR_ENDS_WITH, listOf("PRISE")))).isFalse()
        assertThat(matches(constraint("plan", ConstraintOperator.STR_ENDS_WITH, listOf("PRISE"), caseInsensitive = true))).isTrue()
        assertThat(matches(constraint("plan", ConstraintOperator.STR_CONTAINS, listOf("xyz", "terp")))).isTrue()
        assertThat(matches(constraint("region", ConstraintOperator.STR_CONTAINS, listOf("e")))).isFalse()
    }

    @Test
    fun `should compare numbers, dates and semantic versions`() {
        assertThat(matches(constraint("age", ConstraintOperator.NUM_GTE, value = "42"))).isTrue()
        assertThat(matches(constraint("age", ConstraintOperator.NUM_GT, value = "42"))).isFalse()
        assertThat(matches(constraint("age", ConstraintOperator.NUM_LT, value = "42.5"))).isTrue()
        assertThat(matches(constraint("plan", ConstraintOperator.NUM_EQ, value = "1"))).isFalse()

        assertThat(matches(constraint("currentTime", ConstraintOperator.DATE_AFTER, value = "2026-12-01T00:00:00Z"))).isTrue()
        assertThat(matches(constraint("currentTime", ConstraintOperator.DATE_BEFORE, value = "2026-12-08T13:00:00+02:00"))).isFalse()

        assertThat(matches(constraint("version", ConstraintOperator.SEMVER_LT, value = "2.3.0"))).isTrue()
        assertThat(matches(constraint("version", ConstraintOperator.SEMVER_GT, value = "2.3.0-alpha"))).isTrue()
        assertThat(matches(constraint("version", ConstraintOperator.SEMVER_EQ, value = "2.3.0-beta.1"))).isTrue()
        assertThat(matches(constraint("plan", ConstraintOperator.SEMVER_EQ, value = "1.0.0"))).isFalse()
    }

    @Test
    fun `should check dates against now without currentTime`() {
        // given a context without currentTime
        val now = EvaluationContext()

        // then dates compare with the current time
        assertThat(ConstraintEvaluator.matches(constraint("currentTime", ConstraintOperator.DATE_AFTER, value = "2000-01-01T00:00:00Z"), now)).isTrue()
        assertThat(ConstraintEvaluator.matches(constraint("currentTime", ConstraintOperator.DATE_AFTER, value = "2999-01-01T00:00:00Z"), now)).isFalse()
    }

    @Test
    fun `should invert the result`() {
        assertThat(matches(constraint("country", ConstraintOperator.IN, listOf("PL"), inverted = true))).isFalse()
        assertThat(matches(constraint("region", ConstraintOperator.STR_CONTAINS, listOf("e"), inverted = true))).isTrue()
    }

    @Test
    fun `should require every constraint to match`() {
        val country = constraint("country", ConstraintOperator.IN, listOf("PL"))
        val app = constraint("appName", ConstraintOperator.IN, listOf("billing"))

        assertThat(ConstraintEvaluator.matchesAll(listOf(country), context)).isTrue()
        assertThat(ConstraintEvaluator.matchesAll(listOf(country, app), context)).isFalse()
        assertThat(ConstraintEvaluator.matchesAll(emptyList(), context)).isTrue()
    }

    private fun matches(constraint: io.aether.domain.feature.Constraint): Boolean {
        return ConstraintEvaluator.matches(constraint, context)
    }
}
