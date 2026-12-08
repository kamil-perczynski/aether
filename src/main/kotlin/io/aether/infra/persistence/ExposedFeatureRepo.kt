package io.aether.infra.persistence

import io.aether.domain.feature.Environment
import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureCreate
import io.aether.domain.feature.FeatureEnvironment
import io.aether.domain.feature.FeatureRepo
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.upsert
import org.koin.core.annotation.Singleton
import java.time.OffsetDateTime

@Singleton
@Timed
class ExposedFeatureRepo(private val database: Database) : FeatureRepo {

    override suspend fun findEnvironments(): List<Environment> = suspendTransaction(database) {
        environments()
    }

    override suspend fun findEnvironment(name: String): Environment? = suspendTransaction(database) {
        environments().find { it.name == name }
    }

    override suspend fun findAll(): List<Feature> = suspendTransaction(database) {
        val rows = FeaturesTable.selectAll().orderBy(FeaturesTable.name, SortOrder.ASC).toList()
        withEnvironments(rows)
    }

    override suspend fun find(name: String): Feature? = suspendTransaction(database) {
        val rows = FeaturesTable.selectAll().where { FeaturesTable.name eq name }.toList()
        withEnvironments(rows).singleOrNull()
    }

    override suspend fun create(feature: FeatureCreate): Feature? = suspendTransaction(database) {
        val inserted = FeaturesTable.insertIgnore {
            it[name] = feature.name
            it[project] = "default"
            it[description] = feature.description
            it[type] = feature.type
            it[stale] = false
            it[impressionData] = false
        }.insertedCount
        if (inserted == 0) return@suspendTransaction null

        val rows = FeaturesTable.selectAll().where { FeaturesTable.name eq feature.name }.toList()
        withEnvironments(rows).single()
    }

    override suspend fun delete(name: String): Boolean = suspendTransaction(database) {
        FeaturesTable.deleteWhere { FeaturesTable.name eq name } > 0
    }

    override suspend fun setEnabled(name: String, environment: String, enabled: Boolean): Boolean =
        suspendTransaction(database) {
            val featureExists = FeaturesTable.selectAll().where { FeaturesTable.name eq name }.any()
            val environmentExists = EnvironmentsTable.selectAll().where { EnvironmentsTable.name eq environment }.any()
            if (!featureExists || !environmentExists) return@suspendTransaction false

            FeatureEnvironmentsTable.upsert {
                it[featureName] = name
                it[this.environment] = environment
                it[this.enabled] = enabled
                it[updatedAt] = OffsetDateTime.now()
            }
            true
        }

    // Called inside suspendTransaction; Exposed binds the current transaction to the coroutine
    private fun environments(): List<Environment> =
        EnvironmentsTable.selectAll()
            .orderBy(EnvironmentsTable.sortOrder, SortOrder.ASC)
            .map { Environment(it[EnvironmentsTable.name], it[EnvironmentsTable.type], it[EnvironmentsTable.sortOrder]) }

    /** Every toggle gets an entry per environment; environments without a row are off. */
    private fun withEnvironments(featureRows: List<ResultRow>): List<Feature> {
        if (featureRows.isEmpty()) return emptyList()

        val environments = environments()
        val enabled = FeatureEnvironmentsTable.selectAll()
            .where { FeatureEnvironmentsTable.enabled eq true }
            .map { it[FeatureEnvironmentsTable.featureName] to it[FeatureEnvironmentsTable.environment] }
            .toSet()

        return featureRows.map { row ->
            val name = row[FeaturesTable.name]
            Feature(
                name = name,
                project = row[FeaturesTable.project],
                description = row[FeaturesTable.description],
                type = row[FeaturesTable.type],
                stale = row[FeaturesTable.stale],
                impressionData = row[FeaturesTable.impressionData],
                environments = environments.map { FeatureEnvironment(it, (name to it.name) in enabled) },
                createdAt = row[FeaturesTable.createdAt],
            )
        }
    }
}
