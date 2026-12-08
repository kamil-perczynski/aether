package io.aether.domain.cache

import io.aether.domain.Transactions
import io.aether.domain.audit.Actor
import io.aether.domain.audit.AuditAction
import io.aether.domain.audit.AuditLog
import io.aether.domain.audit.AuditTargetType
import io.aether.domain.feature.FeatureSnapshots
import io.aether.domain.token.ApiTokenService
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger(CacheService::class.java)

@Singleton
class CacheService(
    private val snapshots: FeatureSnapshots,
    private val apiTokenService: ApiTokenService,
    private val auditLog: AuditLog,
    private val transactions: Transactions,
) {

    // This instance only; serialized client payloads follow the snapshot, so dropping it drops them too
    suspend fun clearAll(actor: Actor) {
        log.info("Clearing caches on request of {}", actor.name)
        snapshots.invalidate()
        apiTokenService.clearCache()
        transactions.inTransaction {
            auditLog.record(actor, AuditAction.CACHES_CLEARED, AuditTargetType.SYSTEM, "caches")
        }
    }
}
