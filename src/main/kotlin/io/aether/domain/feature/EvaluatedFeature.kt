package io.aether.domain.feature

data class Strategy(
    val name: String,
    val parameters: Map<String, String>,
)

data class Variant(
    val name: String,
    val enabled: Boolean,
)

data class EvaluatedFeature(
    val name: String,
    val description: String?,
    val type: String,
    val project: String,
    val stale: Boolean,
    val impressionData: Boolean,
    val enabled: Boolean,
    val strategies: List<Strategy>,
    val variants: List<Variant>,
    val variant: Variant,
)
