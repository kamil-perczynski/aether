package io.aether.domain.feature

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import io.aether.domain.Transactions
import io.aether.domain.cache.CacheProps
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

private val log = LoggerFactory.getLogger(FeatureSnapshots::class.java)
private const val KEY = "features"

/** The active toggles SDKs read, built once per change instead of once per poll. */
data class FeatureSnapshot(
    /** Unique per build: payloads derived from a snapshot stay valid while its id does. */
    val id: Long,
    val generation: Long,
    val features: List<Feature>,
) {
    private val byName = features.associateBy { it.name }

    fun find(name: String): Feature? {
        return byName[name]
    }
}

@Singleton
class FeatureSnapshots(
    private val featureRepo: FeatureRepo,
    private val transactions: Transactions,
    props: CacheProps,
    meterRegistry: MeterRegistry,
) {

    private val generation = AtomicLong()
    private val builds = AtomicLong()
    private val cache: Cache<String, FeatureSnapshot> = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofMillis(props.snapshotTtlMs))
        .maximumSize(1)
        .recordStats()
        .build()

    init {
        CaffeineCacheMetrics.monitor(meterRegistry, cache, "aether.feature.snapshot")
    }

    suspend fun current(): FeatureSnapshot {
        // Read before loading: a change committed during the load moves the generation on, so the next read rebuilds
        val current = generation.get()
        val cached = cache.getIfPresent(KEY)
        if (cached != null && cached.generation == current) {
            return cached
        }
        val snapshot = FeatureSnapshot(
            id = builds.incrementAndGet(),
            generation = current,
            features = transactions.inTransaction { featureRepo.findAll() },
        )
        log.debug("Built feature snapshot {} with {} features", snapshot.id, snapshot.features.size)
        cache.put(KEY, snapshot)
        return snapshot
    }

    /** Call after the change has committed, so a rebuild can't read the old state. */
    fun invalidate() {
        generation.incrementAndGet()
        cache.invalidateAll()
    }
}
