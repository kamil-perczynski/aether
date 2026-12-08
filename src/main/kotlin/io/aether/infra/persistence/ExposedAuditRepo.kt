package io.aether.infra.persistence

import io.aether.domain.audit.Actor
import io.aether.domain.audit.AuditAction
import io.aether.domain.audit.AuditEvent
import io.aether.domain.audit.AuditQuery
import io.aether.domain.audit.AuditRepo
import io.aether.domain.audit.AuditTargetType
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.koin.core.annotation.Singleton

@Singleton
@Timed
class ExposedAuditRepo : AuditRepo {

    override fun append(event: AuditEvent) {
        AuditEventsTable.insert {
            it[occurredAt] = event.occurredAt
            it[actorId] = event.actor.id
            it[actorName] = event.actor.name
            it[action] = event.action.name
            it[targetType] = event.targetType.name
            it[targetName] = event.targetName
            it[environment] = event.environment
            it[before] = event.before
            it[after] = event.after
        }
    }

    override fun find(query: AuditQuery): List<AuditEvent> {
        var condition: Op<Boolean> = Op.TRUE
        if (query.targetType != null) {
            condition = condition and (AuditEventsTable.targetType eq query.targetType.name)
        }
        if (query.targetName != null) {
            condition = condition and (AuditEventsTable.targetName eq query.targetName)
        }
        if (query.environment != null) {
            condition = condition and (AuditEventsTable.environment eq query.environment)
        }
        if (query.actor != null) {
            condition = condition and ((AuditEventsTable.actorId eq query.actor) or (AuditEventsTable.actorName eq query.actor))
        }
        if (query.before != null) {
            condition = condition and (AuditEventsTable.id less query.before)
        }
        return AuditEventsTable.selectAll()
            .where(condition)
            .orderBy(AuditEventsTable.id, SortOrder.DESC)
            .limit(query.limit)
            .map(::toAuditEvent)
    }

    private fun toAuditEvent(row: ResultRow): AuditEvent {
        return AuditEvent(
            id = row[AuditEventsTable.id],
            occurredAt = row[AuditEventsTable.occurredAt],
            actor = Actor(id = row[AuditEventsTable.actorId], name = row[AuditEventsTable.actorName]),
            action = AuditAction.valueOf(row[AuditEventsTable.action]),
            targetType = AuditTargetType.valueOf(row[AuditEventsTable.targetType]),
            targetName = row[AuditEventsTable.targetName],
            environment = row[AuditEventsTable.environment],
            before = row[AuditEventsTable.before],
            after = row[AuditEventsTable.after],
        )
    }
}
