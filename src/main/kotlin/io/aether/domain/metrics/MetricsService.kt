package io.aether.domain.metrics

import io.aether.domain.Transactions
import io.aether.domain.environment.EnvironmentRepo
import io.aether.domain.feature.FeatureRepo
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicReference

private val log = LoggerFactory.getLogger(MetricsService::class.java)

@Singleton
class MetricsService(
    private val metricsRepo: MetricsRepo,
    private val featureRepo: FeatureRepo,
    private val environmentRepo: EnvironmentRepo,
    private val transactions: Transactions,
    private val props: MetricsProps,
) {

    private val lastCleanup = AtomicReference<OffsetDateTime?>(null)

    suspend fun register(registration: ClientRegistration) {
        log.debug("Registering {} instance {} in {}", registration.appName, registration.instanceId, registration.environment)
        transactions.inTransaction {
            metricsRepo.saveRegistration(registration)
        }
    }

    // Counts for toggles Aether doesn't know (never created, or archived) are dropped
    suspend fun record(report: MetricsReport) {
        log.debug("Recording metrics of {} toggles from {} in {}", report.toggles.size, report.appName, report.environment)
        transactions.inTransaction {
            metricsRepo.saveRegistration(
                ClientRegistration(report.appName, report.instanceId, report.environment, sdkVersion = null, seenAt = report.stop)
            )
            val known = featureRepo.findActiveNames(report.toggles.map { it.featureName })
            val hour = report.stop.withOffsetSameInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS)
            report.toggles
                .filter { it.featureName in known && (it.yes > 0 || it.no > 0) }
                .forEach {
                    metricsRepo.addBucket(
                        MetricsBucket(it.featureName, report.environment, report.appName, hour, it.yes, it.no, it.variants, report.stop)
                    )
                }
            deleteExpired()
        }
    }

    suspend fun usage(featureName: String): FeatureUsage {
        log.debug("Summarizing usage of feature {}", featureName)
        return transactions.inTransaction {
            featureRepo.find(featureName)
            val now = OffsetDateTime.now()
            val buckets = metricsRepo.findBuckets(featureName, now.minusDays(7))
            val dayAgo = now.minusHours(24)
            FeatureUsage(
                featureName = featureName,
                environments = environmentRepo.findAll().map { environment ->
                    val inEnvironment = buckets.filter { it.environment == environment.name }
                    val lastDay = inEnvironment.filter { !it.lastSeen.isBefore(dayAgo) }
                    EnvironmentUsage(
                        environment = environment.name,
                        last24h = UsageCounts(lastDay.sumOf { it.yes }, lastDay.sumOf { it.no }),
                        last7d = UsageCounts(inEnvironment.sumOf { it.yes }, inEnvironment.sumOf { it.no }),
                        variants7d = inEnvironment
                            .flatMap { it.variants.entries }
                            .groupBy({ it.key }, { it.value })
                            .mapValues { it.value.sum() },
                        lastEvaluatedAt = inEnvironment.maxOfOrNull { it.lastSeen },
                    )
                },
                apps = buckets
                    .groupBy { it.appName to it.environment }
                    .map { (key, appBuckets) -> AppUsage(key.first, key.second, appBuckets.maxOf { it.lastSeen }) }
                    .sortedByDescending { it.lastSeen },
            )
        }
    }

    suspend fun lastEvaluated(): Map<String, OffsetDateTime> {
        log.debug("Finding when each feature was last evaluated")
        return transactions.inTransaction {
            metricsRepo.findLastEvaluated()
        }
    }

    // Piggybacks on ingestion instead of a scheduler; at most once an hour
    private fun deleteExpired() {
        val now = OffsetDateTime.now()
        val previous = lastCleanup.get()
        if (previous != null && Duration.between(previous, now) < Duration.ofHours(1)) {
            return
        }
        if (!lastCleanup.compareAndSet(previous, now)) {
            return
        }
        log.info("Deleting metrics older than {} days", props.retentionDays)
        metricsRepo.deleteBucketsBefore(now.minusDays(props.retentionDays))
    }
}
