package io.aether.domain.evaluation

import java.util.concurrent.ThreadLocalRandom

/** Bucketing shared with the Unleash SDKs, so the server and SDKs put a user in the same bucket. */
object Normalizer {

    private const val VARIANT_SEED = 86028157

    /** 1..100: a user is in a rollout of N% when this is at most N. */
    fun strategyValue(id: String, groupId: String): Int {
        return normalizedValue(id, groupId, 100, seed = 0)
    }

    /** 1..totalWeight: picks the variant whose cumulative weight first reaches it. */
    fun variantValue(id: String, groupId: String, totalWeight: Int): Int {
        return normalizedValue(id, groupId, totalWeight, VARIANT_SEED)
    }

    fun randomId(): String {
        return ThreadLocalRandom.current().nextInt(1, 10_001).toString()
    }

    private fun normalizedValue(id: String, groupId: String, normalizer: Int, seed: Int): Int {
        val hash = Integer.toUnsignedLong(Murmur3.hash32("$groupId:$id".toByteArray(Charsets.UTF_8), seed))
        return (hash % normalizer).toInt() + 1
    }
}
