package io.aether.infra.oidc

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

class ExpiringCache<K : Any, V : Any>(
    private val ttl: Duration,
    private val clock: Clock = Clock.systemUTC(),
) {

    private class Entry<V>(val value: V, val expiresAt: Instant)

    private val entries = ConcurrentHashMap<K, Entry<V>>()

    fun get(key: K): V? {
        val entry = entries[key] ?: return null
        if (!entry.expiresAt.isAfter(clock.instant())) {
            entries.remove(key, entry)
            return null
        }
        return entry.value
    }

    fun put(key: K, value: V) {
        // Expired entries of keys never read again would otherwise pile up
        if (entries.size >= PRUNE_THRESHOLD) {
            prune()
        }
        entries[key] = Entry(value, clock.instant().plus(ttl))
    }

    private fun prune() {
        val now = clock.instant()
        entries.entries.removeIf { !it.value.expiresAt.isAfter(now) }
    }

    private companion object {
        const val PRUNE_THRESHOLD = 1000
    }
}
