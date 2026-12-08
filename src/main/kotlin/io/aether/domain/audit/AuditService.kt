package io.aether.domain.audit

import io.aether.domain.Transactions
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger(AuditService::class.java)

@Singleton
class AuditService(
    private val auditRepo: AuditRepo,
    private val transactions: Transactions,
) {

    suspend fun find(query: AuditQuery): List<AuditEvent> {
        log.debug("Finding audit events {}", query)
        return transactions.inTransaction {
            auditRepo.find(query)
        }
    }
}
