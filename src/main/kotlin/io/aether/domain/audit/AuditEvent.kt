package io.aether.domain.audit

import java.time.OffsetDateTime

enum class AuditAction {
    FEATURE_CREATED,
    FEATURE_UPDATED,
    FEATURE_ARCHIVED,
    FEATURE_RESTORED,
    FEATURE_DELETED,
    FEATURE_ENABLED,
    FEATURE_DISABLED,
    STRATEGY_ADDED,
    STRATEGY_UPDATED,
    STRATEGY_DELETED,
    VARIANTS_UPDATED,
    FEATURE_IMPORTED,
    ENVIRONMENT_CREATED,
    ENVIRONMENT_UPDATED,
    ENVIRONMENT_DELETED,
    API_TOKEN_CREATED,
    API_TOKEN_REVOKED,
    CACHES_CLEARED,
}

enum class AuditTargetType {
    FEATURE,
    ENVIRONMENT,
    API_TOKEN,
    SYSTEM,
}

data class AuditEvent(
    /** Assigned by the database; 0 until stored. */
    val id: Long,
    val occurredAt: OffsetDateTime,
    val actor: Actor,
    val action: AuditAction,
    val targetType: AuditTargetType,
    val targetName: String,
    val environment: String?,
    // Snapshots stored as JSON; read back as plain maps and lists
    val before: Any?,
    val after: Any?,
)

data class AuditQuery(
    val targetType: AuditTargetType?,
    val targetName: String?,
    val environment: String?,
    val actor: String?,
    val before: Long?,
    val limit: Int,
)
