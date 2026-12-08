package io.aether.infra.persistence

import io.aether.domain.metrics.ClientRegistration
import io.aether.domain.metrics.MetricsBucket
import io.aether.domain.metrics.MetricsRepo
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.Coalesce
import org.jetbrains.exposed.v1.core.CustomFunction
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.max
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.javatime.JavaOffsetDateTimeColumnType
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.upsert
import org.koin.core.annotation.Singleton
import java.time.OffsetDateTime

@Singleton
@Timed
class ExposedMetricsRepo : MetricsRepo {

    // Metrics posts carry no SDK version, so they must not erase the one from registration
    override fun saveRegistration(registration: ClientRegistration) {
        ClientInstancesTable.upsert(
            onUpdate = {
                it[ClientInstancesTable.sdkVersion] = Coalesce(insertValue(ClientInstancesTable.sdkVersion), ClientInstancesTable.sdkVersion)
                it[ClientInstancesTable.lastSeen] = insertValue(ClientInstancesTable.lastSeen)
            },
        ) {
            it[appName] = registration.appName
            it[instanceId] = registration.instanceId
            it[environment] = registration.environment
            it[sdkVersion] = registration.sdkVersion
            it[firstSeen] = registration.seenAt
            it[lastSeen] = registration.seenAt
        }
    }

    override fun addBucket(bucket: MetricsBucket) {
        FeatureMetricsTable.upsert(
            onUpdate = {
                it[FeatureMetricsTable.yes] = FeatureMetricsTable.yes + insertValue(FeatureMetricsTable.yes)
                it[FeatureMetricsTable.no] = FeatureMetricsTable.no + insertValue(FeatureMetricsTable.no)
                // Buckets can arrive out of order when an SDK retries
                it[FeatureMetricsTable.lastSeen] = CustomFunction(
                    "GREATEST", JavaOffsetDateTimeColumnType(), FeatureMetricsTable.lastSeen, insertValue(FeatureMetricsTable.lastSeen)
                )
            },
        ) {
            it[featureName] = bucket.featureName
            it[environment] = bucket.environment
            it[appName] = bucket.appName
            it[hour] = bucket.hour
            it[yes] = bucket.yes
            it[no] = bucket.no
            it[lastSeen] = bucket.lastSeen
        }
        bucket.variants.filterValues { it > 0 }.forEach { (variant, count) ->
            FeatureVariantMetricsTable.upsert(
                onUpdate = {
                    it[FeatureVariantMetricsTable.count] = FeatureVariantMetricsTable.count + insertValue(FeatureVariantMetricsTable.count)
                },
            ) {
                it[featureName] = bucket.featureName
                it[environment] = bucket.environment
                it[appName] = bucket.appName
                it[hour] = bucket.hour
                it[FeatureVariantMetricsTable.variant] = variant
                it[FeatureVariantMetricsTable.count] = count
            }
        }
    }

    override fun findBuckets(featureName: String, since: OffsetDateTime): List<MetricsBucket> {
        val variants = FeatureVariantMetricsTable.selectAll()
            .where { (FeatureVariantMetricsTable.featureName eq featureName) and (FeatureVariantMetricsTable.hour greaterEq since) }
            .groupBy(
                { Triple(it[FeatureVariantMetricsTable.environment], it[FeatureVariantMetricsTable.appName], it[FeatureVariantMetricsTable.hour].toInstant()) },
                { it[FeatureVariantMetricsTable.variant] to it[FeatureVariantMetricsTable.count] },
            )
        return FeatureMetricsTable.selectAll()
            .where { (FeatureMetricsTable.featureName eq featureName) and (FeatureMetricsTable.hour greaterEq since) }
            .orderBy(FeatureMetricsTable.hour, SortOrder.ASC)
            .map { row ->
                val key = Triple(row[FeatureMetricsTable.environment], row[FeatureMetricsTable.appName], row[FeatureMetricsTable.hour].toInstant())
                MetricsBucket(
                    featureName = row[FeatureMetricsTable.featureName],
                    environment = row[FeatureMetricsTable.environment],
                    appName = row[FeatureMetricsTable.appName],
                    hour = row[FeatureMetricsTable.hour],
                    yes = row[FeatureMetricsTable.yes],
                    no = row[FeatureMetricsTable.no],
                    variants = variants[key].orEmpty().toMap(),
                    lastSeen = row[FeatureMetricsTable.lastSeen],
                )
            }
    }

    override fun findLastEvaluated(): Map<String, OffsetDateTime> {
        val lastSeen = FeatureMetricsTable.lastSeen.max()
        return FeatureMetricsTable.select(FeatureMetricsTable.featureName, lastSeen)
            .groupBy(FeatureMetricsTable.featureName)
            .mapNotNull { row -> row[lastSeen]?.let { row[FeatureMetricsTable.featureName] to it } }
            .toMap()
    }

    override fun deleteBucketsBefore(hour: OffsetDateTime) {
        FeatureMetricsTable.deleteWhere { FeatureMetricsTable.hour less hour }
        FeatureVariantMetricsTable.deleteWhere { FeatureVariantMetricsTable.hour less hour }
    }
}
