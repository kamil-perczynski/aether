package io.aether.infra.persistence

import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureEnvironment
import io.aether.domain.feature.FeatureRepo
import io.aether.domain.feature.Strategy
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.notInList
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.koin.core.annotation.Singleton

@Singleton
@Timed
class ExposedFeatureRepo : FeatureRepo {

    override fun findAll(): List<Feature> {
        return findWhere(FeaturesTable.archivedAt.isNull())
    }

    override fun find(name: String): Feature {
        return tryFind(name) ?: throw ResourceMissingException(Feature::class.java, name)
    }

    override fun tryFind(name: String): Feature? {
        return findWhere((FeaturesTable.name eq name) and FeaturesTable.archivedAt.isNull()).singleOrNull()
    }

    override fun tryFindAny(name: String): Feature? {
        return findWhere(FeaturesTable.name eq name).singleOrNull()
    }

    override fun findActiveNames(names: Collection<String>): Set<String> {
        if (names.isEmpty()) {
            return emptySet()
        }
        return FeaturesTable.select(FeaturesTable.name)
            .where { (FeaturesTable.name inList names) and FeaturesTable.archivedAt.isNull() }
            .mapTo(mutableSetOf()) { it[FeaturesTable.name] }
    }

    override fun findArchived(): List<Feature> {
        return findWhere(FeaturesTable.archivedAt.isNotNull())
    }

    override fun findArchived(name: String): Feature {
        return findWhere((FeaturesTable.name eq name) and FeaturesTable.archivedAt.isNotNull()).singleOrNull()
            ?: throw ResourceMissingException(Feature::class.java, name)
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
            it[archivedAt] = feature.archivedAt
        }
        FeatureEnvironmentsTable.batchInsert(feature.environments) { state ->
            this[FeatureEnvironmentsTable.featureName] = feature.name
            this[FeatureEnvironmentsTable.environment] = state.environment
            this[FeatureEnvironmentsTable.enabled] = state.enabled
            this[FeatureEnvironmentsTable.variants] = state.variants
        }
        upsertStrategies(feature)
        return find(feature.name)
    }

    override fun update(feature: Feature): Feature {
        FeaturesTable.update({ FeaturesTable.name eq feature.name }) {
            it[description] = feature.description
            it[type] = feature.type
            it[stale] = feature.stale
            it[impressionData] = feature.impressionData
            it[lastModifiedAt] = feature.lastModifiedAt
            it[archivedAt] = feature.archivedAt
        }
        FeatureEnvironmentsTable.batchUpsert(feature.environments) { state ->
            this[FeatureEnvironmentsTable.featureName] = feature.name
            this[FeatureEnvironmentsTable.environment] = state.environment
            this[FeatureEnvironmentsTable.enabled] = state.enabled
            this[FeatureEnvironmentsTable.variants] = state.variants
        }

        val keptIds = feature.environments.flatMap { state -> state.strategies.map { it.id } }
        FeatureStrategiesTable.deleteWhere {
            (FeatureStrategiesTable.featureName eq feature.name) and (FeatureStrategiesTable.id notInList keptIds)
        }
        upsertStrategies(feature)
        return tryFindAny(feature.name) ?: throw ResourceMissingException(Feature::class.java, feature.name)
    }

    override fun delete(feature: Feature) {
        FeaturesTable.deleteWhere { FeaturesTable.name eq feature.name }
    }

    private fun upsertStrategies(feature: Feature) {
        val rows = feature.environments.flatMap { state -> state.strategies.map { state.environment to it } }
        FeatureStrategiesTable.batchUpsert(rows) { (environment, strategy) ->
            this[FeatureStrategiesTable.id] = strategy.id
            this[FeatureStrategiesTable.featureName] = feature.name
            this[FeatureStrategiesTable.environment] = environment
            this[FeatureStrategiesTable.name] = strategy.name
            this[FeatureStrategiesTable.title] = strategy.title
            this[FeatureStrategiesTable.parameters] = strategy.parameters
            this[FeatureStrategiesTable.constraints] = strategy.constraints
            this[FeatureStrategiesTable.variants] = strategy.variants
            this[FeatureStrategiesTable.sortOrder] = strategy.sortOrder
            this[FeatureStrategiesTable.disabled] = strategy.disabled
        }
    }

    private fun findWhere(condition: Op<Boolean>): List<Feature> {
        val featureRows = FeaturesTable.selectAll()
            .where(condition)
            .orderBy(FeaturesTable.name, SortOrder.ASC)
            .toList()
        if (featureRows.isEmpty()) {
            return emptyList()
        }
        val names = featureRows.map { it[FeaturesTable.name] }

        val environments = EnvironmentsTable.selectAll()
            .orderBy(EnvironmentsTable.sortOrder, SortOrder.ASC)
            .map { it[EnvironmentsTable.name] }
        val states = FeatureEnvironmentsTable.selectAll()
            .where { FeatureEnvironmentsTable.featureName inList names }
            .associateBy { it[FeatureEnvironmentsTable.featureName] to it[FeatureEnvironmentsTable.environment] }
        val strategies = FeatureStrategiesTable.selectAll()
            .where { FeatureStrategiesTable.featureName inList names }
            .orderBy(FeatureStrategiesTable.sortOrder, SortOrder.ASC)
            .groupBy(
                { it[FeatureStrategiesTable.featureName] to it[FeatureStrategiesTable.environment] },
                ::toStrategy,
            )

        return featureRows.map { toFeature(it, environments, states, strategies) }
    }

    // Environments added after a toggle was created have no stored state; they count as off
    private fun toFeature(
        row: ResultRow,
        environments: List<String>,
        states: Map<Pair<String, String>, ResultRow>,
        strategies: Map<Pair<String, String>, List<Strategy>>,
    ): Feature {
        val name = row[FeaturesTable.name]
        return Feature(
            name = name,
            project = row[FeaturesTable.project],
            description = row[FeaturesTable.description],
            type = row[FeaturesTable.type],
            stale = row[FeaturesTable.stale],
            impressionData = row[FeaturesTable.impressionData],
            environments = environments.map { environment ->
                val state = states[name to environment]
                FeatureEnvironment(
                    environment = environment,
                    enabled = state?.get(FeatureEnvironmentsTable.enabled) ?: false,
                    strategies = strategies[name to environment].orEmpty(),
                    variants = state?.get(FeatureEnvironmentsTable.variants).orEmpty(),
                )
            },
            createdAt = row[FeaturesTable.createdAt],
            lastModifiedAt = row[FeaturesTable.lastModifiedAt],
            archivedAt = row[FeaturesTable.archivedAt],
        )
    }

    private fun toStrategy(row: ResultRow): Strategy {
        return Strategy(
            id = row[FeatureStrategiesTable.id],
            name = row[FeatureStrategiesTable.name],
            title = row[FeatureStrategiesTable.title],
            parameters = row[FeatureStrategiesTable.parameters],
            constraints = row[FeatureStrategiesTable.constraints],
            variants = row[FeatureStrategiesTable.variants],
            sortOrder = row[FeatureStrategiesTable.sortOrder],
            disabled = row[FeatureStrategiesTable.disabled],
        )
    }
}
