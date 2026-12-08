package io.aether.domain.evaluation

import io.aether.domain.feature.Constraint
import io.aether.domain.feature.ConstraintOperator
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** Constraint operators with the semantics of the Unleash SDKs. */
object ConstraintEvaluator {

    fun matchesAll(constraints: List<Constraint>, context: EvaluationContext): Boolean {
        return constraints.all { matches(it, context) }
    }

    fun matches(constraint: Constraint, context: EvaluationContext): Boolean {
        val result = when (constraint.operator) {
            ConstraintOperator.IN, ConstraintOperator.NOT_IN -> matchesIn(constraint, context)
            ConstraintOperator.STR_CONTAINS,
            ConstraintOperator.STR_STARTS_WITH,
            ConstraintOperator.STR_ENDS_WITH -> matchesString(constraint, context)
            ConstraintOperator.NUM_EQ,
            ConstraintOperator.NUM_GT,
            ConstraintOperator.NUM_GTE,
            ConstraintOperator.NUM_LT,
            ConstraintOperator.NUM_LTE -> matchesNumber(constraint, context)
            ConstraintOperator.DATE_AFTER, ConstraintOperator.DATE_BEFORE -> matchesDate(constraint, context)
            ConstraintOperator.SEMVER_EQ,
            ConstraintOperator.SEMVER_GT,
            ConstraintOperator.SEMVER_LT -> matchesSemVer(constraint, context)
        }
        return if (constraint.inverted) !result else result
    }

    // NOT_IN is true for a missing context value: the value is not among the listed ones.
    // Case-insensitivity only applies to the STR_ operators, as in Unleash.
    private fun matchesIn(constraint: Constraint, context: EvaluationContext): Boolean {
        val found = context.valueOf(constraint.contextName) in cleanValues(constraint.values)
        return if (constraint.operator == ConstraintOperator.IN) found else !found
    }

    private fun matchesString(constraint: Constraint, context: EvaluationContext): Boolean {
        val contextValue = context.valueOf(constraint.contextName) ?: return false
        val ignoreCase = constraint.caseInsensitive
        return cleanValues(constraint.values).any {
            when (constraint.operator) {
                ConstraintOperator.STR_CONTAINS -> contextValue.contains(it, ignoreCase)
                ConstraintOperator.STR_STARTS_WITH -> contextValue.startsWith(it, ignoreCase)
                else -> contextValue.endsWith(it, ignoreCase)
            }
        }
    }

    private fun matchesNumber(constraint: Constraint, context: EvaluationContext): Boolean {
        val expected = constraint.value?.trim()?.toBigDecimalOrNull() ?: return false
        val actual = context.valueOf(constraint.contextName)?.trim()?.toBigDecimalOrNull() ?: return false
        val comparison = actual.compareTo(expected)
        return when (constraint.operator) {
            ConstraintOperator.NUM_EQ -> comparison == 0
            ConstraintOperator.NUM_GT -> comparison > 0
            ConstraintOperator.NUM_GTE -> comparison >= 0
            ConstraintOperator.NUM_LT -> comparison < 0
            else -> comparison <= 0
        }
    }

    // Without currentTime in the context, the constraint is checked against now
    private fun matchesDate(constraint: Constraint, context: EvaluationContext): Boolean {
        val expected = constraint.value?.let(::parseInstant) ?: return false
        val now = context.valueOf(constraint.contextName)?.let(::parseInstant) ?: Instant.now()
        return if (constraint.operator == ConstraintOperator.DATE_AFTER) now.isAfter(expected) else now.isBefore(expected)
    }

    private fun matchesSemVer(constraint: Constraint, context: EvaluationContext): Boolean {
        val expected = constraint.value?.let(SemVer::parse) ?: return false
        val actual = context.valueOf(constraint.contextName)?.let(SemVer::parse) ?: return false
        val comparison = actual.compareTo(expected)
        return when (constraint.operator) {
            ConstraintOperator.SEMVER_EQ -> comparison == 0
            ConstraintOperator.SEMVER_GT -> comparison > 0
            else -> comparison < 0
        }
    }

    private fun cleanValues(values: List<String>): List<String> {
        return values.map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun parseInstant(text: String): Instant? {
        return try {
            OffsetDateTime.parse(text.trim()).toInstant()
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
