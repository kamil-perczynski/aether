package io.aether.domain.feature

import io.aether.domain.environment.Environment
import java.time.OffsetDateTime

data class FeatureEnvironment(
    val environment: String,
    val enabled: Boolean,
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
        return environments.any { it.environment == environment && it.enabled }
    }

    fun withEnabled(environment: Environment, enabled: Boolean, modifiedAt: OffsetDateTime): Feature {
        return copy(
            environments = environments.map {
                if (it.environment == environment.name) it.copy(enabled = enabled) else it
            },
            lastModifiedAt = modifiedAt,
        )
    }
}

data class FeatureCreate(
    val name: String,
    val description: String?,
    val type: String?,
)
