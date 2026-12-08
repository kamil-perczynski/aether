package io.aether.infra.persistence

import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureEnvironment
import io.aether.domain.feature.FeatureRepo
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.koin.core.annotation.Singleton

@Singleton
@Timed
class ExposedFeatureRepo : FeatureRepo {

    override fun findAll(): List<Feature> {
        return findWhere(Op.TRUE)
    }

    override fun find(name: String): Feature {
        return tryFind(name) ?: throw ResourceMissingException(Feature::class.java, name)
    }

    override fun tryFind(name: String): Feature? {
        return findWhere(FeaturesTable.name eq name).singleOrNull()
    }

    override fun create(feature: Feature): Feature {
        FeaturesTable.insert {
            it[name] = feature.name
            it[project] = feature.project
            it[description] = feature.description
            it[type] = feature.type
            it[stale] = feature.stale
            it[impressionData] = feature.impressionData
            it[createdAt] = feature.createdAt
            it[lastModifiedAt] = feature.lastModifiedAt
        }
        FeatureEnvironmentsTable.batchInsert(feature.environments) { state ->
            this[FeatureEnvironmentsTable.featureName] = feature.name
            this[FeatureEnvironmentsTable.environment] = state.environment
            this[FeatureEnvironmentsTable.enabled] = state.enabled
        }
        return find(feature.name)
    }

    override fun update(feature: Feature): Feature {
        FeaturesTable.update({ FeaturesTable.name eq feature.name }) {
            it[description] = feature.description
            it[type] = feature.type
            it[stale] = feature.stale
            it[impressionData] = feature.impressionData
            it[lastModifiedAt] = feature.lastModifiedAt
        }
        FeatureEnvironmentsTable.batchUpsert(feature.environments) { state ->
            this[FeatureEnvironmentsTable.featureName] = feature.name
            this[FeatureEnvironmentsTable.environment] = state.environment
            this[FeatureEnvironmentsTable.enabled] = state.enabled
        }
        return find(feature.name)
    }

    override fun delete(feature: Feature) {
        FeaturesTable.deleteWhere { FeaturesTable.name eq feature.name }
    }

    private fun findWhere(condition: Op<Boolean>): List<Feature> {
        val featureRows = FeaturesTable.selectAll()
            .where(condition)
            .orderBy(FeaturesTable.name, SortOrder.ASC)
            .toList()
        if (featureRows.isEmpty()) {
            return emptyList()
        }

        val environments = EnvironmentsTable.selectAll()
            .orderBy(EnvironmentsTable.sortOrder, SortOrder.ASC)
            .map { it[EnvironmentsTable.name] }
        val enabled = FeatureEnvironmentsTable.selectAll()
            .where { FeatureEnvironmentsTable.enabled eq true }
            .map { it[FeatureEnvironmentsTable.featureName] to it[FeatureEnvironmentsTable.environment] }
            .toSet()

        return featureRows.map { toFeature(it, environments, enabled) }
    }

    // Environments added after a toggle was created have no stored state; they count as off
    private fun toFeature(row: ResultRow, environments: List<String>, enabled: Set<Pair<String, String>>): Feature {
        val name = row[FeaturesTable.name]
        return Feature(
            name = name,
            project = row[FeaturesTable.project],
            description = row[FeaturesTable.description],
            type = row[FeaturesTable.type],
            stale = row[FeaturesTable.stale],
            impressionData = row[FeaturesTable.impressionData],
            environments = environments.map { FeatureEnvironment(it, (name to it) in enabled) },
            createdAt = row[FeaturesTable.createdAt],
            lastModifiedAt = row[FeaturesTable.lastModifiedAt],
        )
    }
}
