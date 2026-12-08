package io.aether.domain.feature

interface FeatureRepo {
    fun findAll(): List<Feature>
    fun find(name: String): Feature
    fun tryFind(name: String): Feature?
    fun create(feature: Feature): Feature
    fun update(feature: Feature): Feature
    fun delete(feature: Feature)
}
