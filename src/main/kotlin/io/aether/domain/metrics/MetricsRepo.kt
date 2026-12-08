package io.aether.domain.metrics

import java.time.OffsetDateTime

interface MetricsRepo {
    fun saveRegistration(registration: ClientRegistration)

    /** Adds the bucket's counts to what is stored for the same toggle, environment, app and hour. */
    fun addBucket(bucket: MetricsBucket)

    fun findBuckets(featureName: String, since: OffsetDateTime): List<MetricsBucket>

    fun findLastEvaluated(): Map<String, OffsetDateTime>

    fun deleteBucketsBefore(hour: OffsetDateTime)
}
