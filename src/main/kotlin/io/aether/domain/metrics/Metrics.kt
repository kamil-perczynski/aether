package io.aether.domain.metrics

import java.time.OffsetDateTime

data class ClientRegistration(
    val appName: String,
    val instanceId: String,
    val environment: String,
    val sdkVersion: String?,
    val seenAt: OffsetDateTime,
)

/** One SDK metrics bucket: evaluation counts per toggle since the SDK's previous report. */
data class MetricsReport(
    val appName: String,
    val instanceId: String,
    val environment: String,
    val stop: OffsetDateTime,
    val toggles: List<ToggleCounts>,
)

data class ToggleCounts(
    val featureName: String,
    val yes: Long,
    val no: Long,
    val variants: Map<String, Long>,
)

/** Counts for one toggle, environment and app within an hour. */
data class MetricsBucket(
    val featureName: String,
    val environment: String,
    val appName: String,
    val hour: OffsetDateTime,
    val yes: Long,
    val no: Long,
    val variants: Map<String, Long>,
    val lastSeen: OffsetDateTime,
)

data class FeatureUsage(
    val featureName: String,
    val environments: List<EnvironmentUsage>,
    val apps: List<AppUsage>,
) {
    val lastEvaluatedAt: OffsetDateTime?
        get() = environments.mapNotNull { it.lastEvaluatedAt }.maxOrNull()
}

data class EnvironmentUsage(
    val environment: String,
    val last24h: UsageCounts,
    val last7d: UsageCounts,
    val variants7d: Map<String, Long>,
    val lastEvaluatedAt: OffsetDateTime?,
)

data class UsageCounts(
    val yes: Long,
    val no: Long,
)

data class AppUsage(
    val appName: String,
    val environment: String,
    val lastSeen: OffsetDateTime,
)
