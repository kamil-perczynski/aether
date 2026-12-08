package io.aether.domain.feature

import io.aether.domain.Transactions
import io.aether.domain.cache.CacheProps
import io.aether.domain.featureEnvironment
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime

class FeatureSnapshotsTest {

    private val repo = SnapshotFeatureRepo()
    private val snapshots = FeatureSnapshots(repo, DirectTransactions, CacheProps(), SimpleMeterRegistry())

    @Test
    fun `should load once until invalidated`() {
        runTest {
            // when reading twice, invalidating, and reading again
            val first = snapshots.current()
            val second = snapshots.current()
            snapshots.invalidate()
            val third = snapshots.current()

            // then the database was read twice, and the rebuilt snapshot has a new id
            assertThat(repo.loads).isEqualTo(2)
            assertThat(second).isSameAs(first)
            assertThat(third.id).isNotEqualTo(first.id)
        }
    }

    @Test
    fun `should not keep a snapshot built while a change was committing`() {
        runTest {
            // given a change that commits while the snapshot is being loaded
            repo.duringLoad = { snapshots.invalidate() }

            // when reading, and reading again
            snapshots.current()
            repo.duringLoad = {}
            snapshots.current()

            // then the second read rebuilt instead of serving the possibly stale first snapshot
            assertThat(repo.loads).isEqualTo(2)
        }
    }

    private object DirectTransactions : Transactions {
        override suspend fun <T> inTransaction(block: suspend () -> T): T {
            return block()
        }
    }

    private class SnapshotFeatureRepo : FeatureRepo {
        var loads = 0
        var duringLoad: () -> Unit = {}

        override fun findAll(): List<Feature> {
            loads++
            duringLoad()
            val now = OffsetDateTime.now()
            return listOf(Feature("f", "default", null, "release", false, false, listOf(featureEnvironment()), now, now, null))
        }

        override fun find(name: String): Feature = throw UnsupportedOperationException()
        override fun tryFind(name: String): Feature? = throw UnsupportedOperationException()
        override fun tryFindAny(name: String): Feature? = throw UnsupportedOperationException()
        override fun findActiveNames(names: Collection<String>): Set<String> = throw UnsupportedOperationException()
        override fun findArchived(): List<Feature> = throw UnsupportedOperationException()
        override fun findArchived(name: String): Feature = throw UnsupportedOperationException()
        override fun create(feature: Feature): Feature = throw UnsupportedOperationException()
        override fun update(feature: Feature): Feature = throw UnsupportedOperationException()
        override fun delete(feature: Feature) = throw UnsupportedOperationException()
    }
}
