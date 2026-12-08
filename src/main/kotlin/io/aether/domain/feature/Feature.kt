package io.aether.domain.feature

import java.time.OffsetDateTime

data class FeatureEnvironment(
    val environment: String,
    val enabled: Boolean,
    val strategies: List<Strategy>,
    val variants: List<Variant>,
)

data class Feature(
    val name: String,
    val project: String,
    val description: String?,
    val type: String,
    val stale: Boolean,
    val impressionData: Boolean,
    val environments: List<FeatureEnvironment>,
    val createdAt: OffsetDateTime,
    val lastModifiedAt: OffsetDateTime,
) {
    fun isEnabledIn(environment: String): Boolean {
        return stateIn(environment).enabled
    }

    // Environments without stored state, e.g. a token's environment unknown to an old toggle, count as off
    fun stateIn(environment: String): FeatureEnvironment {
        return environments.firstOrNull { it.environment == environment }
            ?: FeatureEnvironment(environment, enabled = false, strategies = emptyList(), variants = emptyList())
    }

    fun withState(state: FeatureEnvironment, modifiedAt: OffsetDateTime): Feature {
        return copy(
            environments = environments.map { if (it.environment == state.environment) state else it },
            lastModifiedAt = modifiedAt,
        )
    }
}

data class FeatureCreate(
    val name: String,
    val description: String?,
    val type: String?,
)
