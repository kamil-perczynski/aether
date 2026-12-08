package io.aether.domain.audit

interface AuditRepo {
    fun append(event: AuditEvent)

    /** Newest first; [AuditQuery.before] pages by event id. */
    fun find(query: AuditQuery): List<AuditEvent>
}
