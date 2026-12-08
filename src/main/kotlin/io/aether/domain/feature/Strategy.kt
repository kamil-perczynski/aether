package io.aether.domain.feature

import java.util.UUID

data class Strategy(
    val id: UUID,
    val name: String,
    val title: String?,
    val parameters: Map<String, String>,
    val constraints: List<Constraint>,
    val variants: List<Variant>,
    val sortOrder: Int,
    val disabled: Boolean,
)

data class StrategyWrite(
    val name: String,
    val title: String?,
    val parameters: Map<String, String>,
    val constraints: List<Constraint>,
    val variants: List<VariantWrite>,
    val sortOrder: Int?,
    val disabled: Boolean,
)

data class Constraint(
    val contextName: String,
    val operator: ConstraintOperator,
    val values: List<String>,
    val value: String?,
    val inverted: Boolean,
    val caseInsensitive: Boolean,
)

enum class ConstraintOperator {
    IN,
    NOT_IN,
    STR_CONTAINS,
    STR_STARTS_WITH,
    STR_ENDS_WITH,
    NUM_EQ,
    NUM_GT,
    NUM_GTE,
    NUM_LT,
    NUM_LTE,
    DATE_AFTER,
    DATE_BEFORE,
    SEMVER_EQ,
    SEMVER_GT,
    SEMVER_LT,
}

/** Names of the Unleash built-in strategies that Aether evaluates. */
object StrategyNames {
    const val DEFAULT = "default"
    const val FLEXIBLE_ROLLOUT = "flexibleRollout"
    const val USER_WITH_ID = "userWithId"
    const val REMOTE_ADDRESS = "remoteAddress"
    const val APPLICATION_HOSTNAME = "applicationHostname"

    val ALL = setOf(DEFAULT, FLEXIBLE_ROLLOUT, USER_WITH_ID, REMOTE_ADDRESS, APPLICATION_HOSTNAME)
}
