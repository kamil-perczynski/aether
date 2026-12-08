package io.aether.domain

import io.aether.domain.audit.Actor
import io.aether.domain.feature.Constraint
import io.aether.domain.feature.ConstraintOperator
import io.aether.domain.feature.FeatureCreate
import io.aether.domain.feature.FeatureEnvironment
import io.aether.domain.feature.Strategy
import io.aether.domain.feature.StrategyWrite
import io.aether.domain.feature.Variant
import io.aether.domain.feature.VariantOverride
import io.aether.domain.feature.VariantPayload
import io.aether.domain.feature.VariantWrite
import io.aether.domain.feature.WeightType
import io.aether.domain.token.ApiTokenCreate
import io.aether.domain.token.ApiTokenType
import java.util.UUID

val TEST_ACTOR = Actor(id = "test", name = "test")

fun uniqueName(prefix: String): String {
    return "$prefix-${UUID.randomUUID().toString().take(8)}"
}

fun featureCreate(
    name: String = uniqueName("feature"),
    type: String? = null,
    description: String? = null,
): FeatureCreate {
    return FeatureCreate(name = name, description = description, type = type)
}

fun apiTokenCreate(type: ApiTokenType, environment: String): ApiTokenCreate {
    return ApiTokenCreate(name = uniqueName("token"), type = type, environment = environment)
}

fun strategyWrite(
    name: String,
    parameters: Map<String, String> = emptyMap(),
    constraints: List<Constraint> = emptyList(),
    variants: List<VariantWrite> = emptyList(),
    sortOrder: Int? = null,
    disabled: Boolean = false,
): StrategyWrite {
    return StrategyWrite(
        name = name,
        title = null,
        parameters = parameters,
        constraints = constraints,
        variants = variants,
        sortOrder = sortOrder,
        disabled = disabled,
    )
}

fun strategy(
    name: String,
    parameters: Map<String, String> = emptyMap(),
    constraints: List<Constraint> = emptyList(),
    variants: List<Variant> = emptyList(),
    sortOrder: Int = 0,
    disabled: Boolean = false,
): Strategy {
    return Strategy(
        id = UUID.randomUUID(),
        name = name,
        title = null,
        parameters = parameters,
        constraints = constraints,
        variants = variants,
        sortOrder = sortOrder,
        disabled = disabled,
    )
}

fun constraint(
    contextName: String,
    operator: ConstraintOperator,
    values: List<String> = emptyList(),
    value: String? = null,
    inverted: Boolean = false,
    caseInsensitive: Boolean = false,
): Constraint {
    return Constraint(
        contextName = contextName,
        operator = operator,
        values = values,
        value = value,
        inverted = inverted,
        caseInsensitive = caseInsensitive,
    )
}

fun variantWrite(
    name: String,
    weight: Int? = null,
    stickiness: String? = null,
    payload: VariantPayload? = null,
    overrides: List<VariantOverride> = emptyList(),
): VariantWrite {
    return VariantWrite(
        name = name,
        weight = weight,
        weightType = if (weight == null) WeightType.VARIABLE else WeightType.FIX,
        stickiness = stickiness,
        payload = payload,
        overrides = overrides,
    )
}

fun variant(
    name: String,
    weight: Int,
    stickiness: String = "default",
    payload: VariantPayload? = null,
    overrides: List<VariantOverride> = emptyList(),
): Variant {
    return Variant(
        name = name,
        weight = weight,
        weightType = WeightType.VARIABLE,
        stickiness = stickiness,
        payload = payload,
        overrides = overrides,
    )
}

fun featureEnvironment(
    enabled: Boolean = true,
    strategies: List<Strategy> = emptyList(),
    variants: List<Variant> = emptyList(),
): FeatureEnvironment {
    return FeatureEnvironment(environment = "development", enabled = enabled, strategies = strategies, variants = variants)
}
