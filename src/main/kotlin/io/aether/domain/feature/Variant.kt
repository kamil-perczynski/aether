package io.aether.domain.feature

data class Variant(
    val name: String,
    // Out of 1000, like Unleash; variable weights are spread over what fixed ones leave
    val weight: Int,
    val weightType: WeightType,
    val stickiness: String,
    val payload: VariantPayload?,
    val overrides: List<VariantOverride>,
)

data class VariantWrite(
    val name: String,
    val weight: Int?,
    val weightType: WeightType,
    val stickiness: String?,
    val payload: VariantPayload?,
    val overrides: List<VariantOverride>,
)

data class VariantPayload(
    val type: String,
    val value: String,
)

data class VariantOverride(
    val contextName: String,
    val values: List<String>,
)

enum class WeightType(val value: String) {
    VARIABLE("variable"),
    FIX("fix"),
}
