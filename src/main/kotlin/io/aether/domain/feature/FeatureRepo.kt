package io.aether.domain.feature

/** Archived toggles are invisible to everything but the archive methods. */
interface FeatureRepo {
    fun findAll(): List<Feature>
    fun find(name: String): Feature
    fun tryFind(name: String): Feature?

    /** Active or archived: archived toggles keep their name reserved. */
    fun tryFindAny(name: String): Feature?
    fun findActiveNames(names: Collection<String>): Set<String>
    fun findArchived(): List<Feature>
    fun findArchived(name: String): Feature
    fun create(feature: Feature): Feature
    fun update(feature: Feature): Feature
    fun delete(feature: Feature)
}
