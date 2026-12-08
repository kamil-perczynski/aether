package io.aether.domain.feature

import java.time.OffsetDateTime

data class Environment(
    val name: String,
    val type: String,
    val sortOrder: Int,
)

data class FeatureEnvironment(
    val environment: Environment,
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
) {
    fun isEnabledIn(environment: String): Boolean =
        environments.any { it.environment.name == environment && it.enabled }
}

data class FeatureCreate(
    val name: String,
    val description: String?,
    val type: String,
)
