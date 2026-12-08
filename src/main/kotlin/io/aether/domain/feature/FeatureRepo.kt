package io.aether.domain.feature

interface FeatureRepo {
    suspend fun findEnvironments(): List<Environment>
    suspend fun findEnvironment(name: String): Environment?
    suspend fun findAll(): List<Feature>
    suspend fun find(name: String): Feature?

    /** Returns null when a toggle with this name already exists. */
    suspend fun create(feature: FeatureCreate): Feature?

    /** Returns false when the toggle does not exist. */
    suspend fun delete(name: String): Boolean

    /** Returns false when the toggle or the environment does not exist. */
    suspend fun setEnabled(name: String, environment: String, enabled: Boolean): Boolean
}
