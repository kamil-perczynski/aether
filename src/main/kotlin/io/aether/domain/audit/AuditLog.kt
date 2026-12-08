package io.aether.domain.audit

import org.koin.core.annotation.Singleton
import java.time.OffsetDateTime

/** Records changes; services call it inside their transaction so the event commits with the change. */
@Singleton
class AuditLog(private val auditRepo: AuditRepo) {

    fun record(
        actor: Actor,
        action: AuditAction,
        targetType: AuditTargetType,
        targetName: String,
        environment: String? = null,
        before: Any? = null,
        after: Any? = null,
    ) {
        auditRepo.append(
            AuditEvent(
                id = 0,
                occurredAt = OffsetDateTime.now(),
                actor = actor,
                action = action,
                targetType = targetType,
                targetName = targetName,
                environment = environment,
                before = before,
                after = after,
            )
        )
    }
}
