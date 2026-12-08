package io.aether.domain.feature

import io.aether.domain.evaluation.ConstraintEvaluator
import io.aether.domain.evaluation.SemVer
import io.github.ktor_batterypack.core.exception.ErrorCodeException
import java.util.UUID

/** Checks a strategy the way Unleash would accept it, and fills the parameter defaults its UI sets. */
object StrategyRules {

    fun build(id: UUID, command: StrategyWrite, featureName: String, sortOrder: Int): Strategy {
        if (command.name !in StrategyNames.ALL) {
            invalid("unknown strategy ${command.name}, expected one of ${StrategyNames.ALL.joinToString()}")
        }
        command.constraints.forEach(::checkConstraint)
        return Strategy(
            id = id,
            name = command.name,
            title = command.title?.trim()?.takeIf { it.isNotEmpty() },
            parameters = parameters(command.name, command.parameters, featureName),
            constraints = command.constraints.map { it.copy(contextName = it.contextName.trim(), values = cleanValues(it.values)) },
            variants = VariantRules.build(command.variants, allowOverrides = false),
            sortOrder = command.sortOrder ?: sortOrder,
            disabled = command.disabled,
        )
    }

    private fun parameters(name: String, parameters: Map<String, String>, featureName: String): Map<String, String> {
        val trimmed = parameters.mapValues { it.value.trim() }
        return when (name) {
            StrategyNames.FLEXIBLE_ROLLOUT -> {
                val rollout = trimmed["rollout"]?.toIntOrNull()
                if (rollout == null || rollout !in 0..100) {
                    invalid("flexibleRollout needs a rollout between 0 and 100")
                }
                trimmed + mapOf(
                    "rollout" to rollout.toString(),
                    "stickiness" to (trimmed["stickiness"]?.takeIf { it.isNotEmpty() } ?: "default"),
                    "groupId" to (trimmed["groupId"]?.takeIf { it.isNotEmpty() } ?: featureName),
                )
            }
            StrategyNames.USER_WITH_ID -> trimmed + ("userIds" to listParameter(trimmed, "userIds"))
            StrategyNames.REMOTE_ADDRESS -> trimmed + ("IPs" to listParameter(trimmed, "IPs"))
            StrategyNames.APPLICATION_HOSTNAME -> trimmed + ("hostNames" to listParameter(trimmed, "hostNames"))
            else -> trimmed
        }
    }

    private fun listParameter(parameters: Map<String, String>, key: String): String {
        val values = cleanValues(parameters[key].orEmpty().split(","))
        if (values.isEmpty()) {
            invalid("$key needs at least one value")
        }
        return values.joinToString(",")
    }

    private fun checkConstraint(constraint: Constraint) {
        if (constraint.contextName.isBlank()) {
            invalid("a constraint needs a context field")
        }
        val value = constraint.value?.trim()
        when (constraint.operator) {
            ConstraintOperator.IN,
            ConstraintOperator.NOT_IN,
            ConstraintOperator.STR_CONTAINS,
            ConstraintOperator.STR_STARTS_WITH,
            ConstraintOperator.STR_ENDS_WITH -> if (cleanValues(constraint.values).isEmpty()) {
                invalid("${constraint.operator} on ${constraint.contextName} needs at least one value")
            }
            ConstraintOperator.NUM_EQ,
            ConstraintOperator.NUM_GT,
            ConstraintOperator.NUM_GTE,
            ConstraintOperator.NUM_LT,
            ConstraintOperator.NUM_LTE -> if (value?.toBigDecimalOrNull() == null) {
                invalid("${constraint.operator} on ${constraint.contextName} needs a number")
            }
            ConstraintOperator.DATE_AFTER, ConstraintOperator.DATE_BEFORE -> if (value == null || ConstraintEvaluator.parseInstant(value) == null) {
                invalid("${constraint.operator} needs an ISO-8601 date-time with an offset, e.g. 2026-12-24T18:00:00Z")
            }
            ConstraintOperator.SEMVER_EQ, ConstraintOperator.SEMVER_GT, ConstraintOperator.SEMVER_LT -> if (value == null || SemVer.parse(value) == null) {
                invalid("${constraint.operator} on ${constraint.contextName} needs a semantic version, e.g. 1.2.3")
            }
        }
    }

    private fun cleanValues(values: List<String>): List<String> {
        return values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private fun invalid(reason: String): Nothing {
        throw ErrorCodeException(FeatureErrorCode.STRATEGY_INVALID, reason)
    }
}
