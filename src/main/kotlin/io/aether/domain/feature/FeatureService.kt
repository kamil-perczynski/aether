package io.aether.domain.feature

import io.aether.domain.Transactions
import io.aether.domain.audit.Actor
import io.aether.domain.audit.AuditAction
import io.aether.domain.audit.AuditLog
import io.aether.domain.audit.AuditTargetType
import io.aether.domain.environment.EnvironmentRepo
import io.aether.domain.evaluation.EvaluationContext
import io.aether.domain.evaluation.FeatureEvaluator
import io.github.ktor_batterypack.core.exception.ErrorCodeException
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.UUID

private val log = LoggerFactory.getLogger(FeatureService::class.java)

@Singleton
class FeatureService(
    private val featureRepo: FeatureRepo,
    private val environmentRepo: EnvironmentRepo,
    private val featureEvaluator: FeatureEvaluator,
    private val auditLog: AuditLog,
    private val snapshots: FeatureSnapshots,
    private val transactions: Transactions,
) {

    suspend fun findAll(): List<Feature> {
        log.debug("Finding all features")
        return transactions.inTransaction {
            featureRepo.findAll()
        }
    }

    suspend fun find(name: String): Feature {
        log.debug("Finding feature {}", name)
        return transactions.inTransaction {
            featureRepo.find(name)
        }
    }

    suspend fun findArchived(): List<Feature> {
        log.debug("Finding archived features")
        return transactions.inTransaction {
            featureRepo.findArchived()
        }
    }

    suspend fun create(command: FeatureCreate, actor: Actor): Feature {
        log.info("Creating feature {} of type {}", command.name, command.type ?: DEFAULT_TYPE)
        return change {
            if (featureRepo.tryFindAny(command.name) != null) {
                throw ErrorCodeException(FeatureErrorCode.FEATURE_EXISTS)
            }
            val now = OffsetDateTime.now()
            val feature = featureRepo.create(
                Feature(
                    name = command.name,
                    project = DEFAULT_PROJECT,
                    description = command.description?.takeIf { it.isNotBlank() },
                    type = command.type ?: DEFAULT_TYPE,
                    stale = false,
                    impressionData = false,
                    environments = environmentRepo.findAll().map {
                        FeatureEnvironment(it.name, enabled = false, strategies = emptyList(), variants = emptyList())
                    },
                    createdAt = now,
                    lastModifiedAt = now,
                    archivedAt = null,
                )
            )
            auditLog.record(actor, AuditAction.FEATURE_CREATED, AuditTargetType.FEATURE, feature.name, after = details(feature))
            feature
        }
    }

    suspend fun update(name: String, command: FeatureUpdate, actor: Actor): Feature {
        log.info("Updating feature {}", name)
        return change {
            val feature = featureRepo.find(name)
            val changed = feature.copy(
                description = if (command.description == null) feature.description else command.description.trim().takeIf { it.isNotEmpty() },
                type = command.type ?: feature.type,
                stale = command.stale ?: feature.stale,
                impressionData = command.impressionData ?: feature.impressionData,
            )
            if (details(changed) == details(feature)) {
                feature
            } else {
                val updated = featureRepo.update(changed.copy(lastModifiedAt = OffsetDateTime.now()))
                auditLog.record(actor, AuditAction.FEATURE_UPDATED, AuditTargetType.FEATURE, name, before = details(feature), after = details(updated))
                updated
            }
        }
    }

    // SDKs no longer receive archived toggles, so they evaluate them as unknown: off
    suspend fun archive(name: String, actor: Actor) {
        log.info("Archiving feature {}", name)
        change {
            val feature = featureRepo.find(name)
            val now = OffsetDateTime.now()
            featureRepo.update(feature.copy(archivedAt = now, lastModifiedAt = now))
            auditLog.record(actor, AuditAction.FEATURE_ARCHIVED, AuditTargetType.FEATURE, name)
        }
    }

    suspend fun restore(name: String, actor: Actor): Feature {
        log.info("Restoring feature {}", name)
        return change {
            val feature = featureRepo.findArchived(name)
            val restored = featureRepo.update(feature.copy(archivedAt = null, lastModifiedAt = OffsetDateTime.now()))
            auditLog.record(actor, AuditAction.FEATURE_RESTORED, AuditTargetType.FEATURE, name)
            restored
        }
    }

    // Only archived toggles can be deleted, so a delete never surprises running SDKs
    suspend fun delete(name: String, actor: Actor) {
        log.info("Deleting archived feature {}", name)
        change {
            val feature = featureRepo.findArchived(name)
            featureRepo.delete(feature)
            auditLog.record(actor, AuditAction.FEATURE_DELETED, AuditTargetType.FEATURE, name, before = details(feature))
        }
    }

    suspend fun setEnabled(name: String, environment: String, enabled: Boolean, actor: Actor): Feature {
        log.info("Turning feature {} {} in {}", name, if (enabled) "on" else "off", environment)
        return change {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            if (state.enabled == enabled) {
                feature
            } else {
                val updated = featureRepo.update(feature.withState(state.copy(enabled = enabled), OffsetDateTime.now()))
                val action = if (enabled) AuditAction.FEATURE_ENABLED else AuditAction.FEATURE_DISABLED
                auditLog.record(actor, action, AuditTargetType.FEATURE, name, environment = state.environment)
                updated
            }
        }
    }

    suspend fun addStrategy(name: String, environment: String, command: StrategyWrite, actor: Actor): Feature {
        log.info("Adding {} strategy to feature {} in {}", command.name, name, environment)
        return change {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            val nextSortOrder = (state.strategies.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val strategy = StrategyRules.build(UUID.randomUUID(), command, feature.name, nextSortOrder)
            val strategies = (state.strategies + strategy).sortedBy { it.sortOrder }
            val updated = featureRepo.update(feature.withState(state.copy(strategies = strategies), OffsetDateTime.now()))
            auditLog.record(actor, AuditAction.STRATEGY_ADDED, AuditTargetType.FEATURE, name, environment = state.environment, after = strategy)
            updated
        }
    }

    suspend fun updateStrategy(name: String, environment: String, strategyId: UUID, command: StrategyWrite, actor: Actor): Feature {
        log.info("Updating strategy {} of feature {} in {}", strategyId, name, environment)
        return change {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            val existing = findStrategy(state, strategyId)
            val strategy = StrategyRules.build(existing.id, command, feature.name, existing.sortOrder)
            val strategies = state.strategies.map { if (it.id == strategyId) strategy else it }.sortedBy { it.sortOrder }
            val updated = featureRepo.update(feature.withState(state.copy(strategies = strategies), OffsetDateTime.now()))
            auditLog.record(
                actor, AuditAction.STRATEGY_UPDATED, AuditTargetType.FEATURE, name,
                environment = state.environment, before = existing, after = strategy,
            )
            updated
        }
    }

    suspend fun deleteStrategy(name: String, environment: String, strategyId: UUID, actor: Actor): Feature {
        log.info("Deleting strategy {} of feature {} in {}", strategyId, name, environment)
        return change {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            val existing = findStrategy(state, strategyId)
            val strategies = state.strategies.filter { it.id != strategyId }
            val updated = featureRepo.update(feature.withState(state.copy(strategies = strategies), OffsetDateTime.now()))
            auditLog.record(actor, AuditAction.STRATEGY_DELETED, AuditTargetType.FEATURE, name, environment = state.environment, before = existing)
            updated
        }
    }

    suspend fun setVariants(name: String, environment: String, commands: List<VariantWrite>, actor: Actor): Feature {
        log.info("Setting {} variants of feature {} in {}", commands.size, name, environment)
        return change {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            val variants = VariantRules.build(commands, allowOverrides = true)
            val updated = featureRepo.update(feature.withState(state.copy(variants = variants), OffsetDateTime.now()))
            auditLog.record(
                actor, AuditAction.VARIANTS_UPDATED, AuditTargetType.FEATURE, name,
                environment = state.environment, before = state.variants, after = variants,
            )
            updated
        }
    }

    // SDK reads come from the snapshot, so polls don't query the database between changes
    suspend fun clientFeatures(environment: String): ClientFeatures {
        log.debug("Listing client features in {}", environment)
        val snapshot = snapshots.current()
        return ClientFeatures(snapshotId = snapshot.id, features = snapshot.features.map { toClientFeature(it, environment) })
    }

    suspend fun clientFeature(name: String, environment: String): ClientFeature {
        log.debug("Finding client feature {} in {}", name, environment)
        val feature = snapshots.current().find(name) ?: throw ResourceMissingException(Feature::class.java, name)
        return toClientFeature(feature, environment)
    }

    suspend fun evaluateEnabled(environment: String, context: EvaluationContext): List<EvaluatedFeature> {
        log.debug("Evaluating enabled features in {}", environment)
        return snapshots.current().features
            .map { evaluate(it, environment, context) }
            .filter { it.enabled }
    }

    suspend fun playground(query: PlaygroundQuery): List<PlaygroundResult> {
        log.debug("Evaluating playground for environments {} and features {}", query.environments, query.features)
        return transactions.inTransaction {
            val environments = if (query.environments.isEmpty()) {
                environmentRepo.findAll().map { it.name }
            } else {
                query.environments.distinct().map { environmentRepo.find(it).name }
            }
            val features = if (query.features.isEmpty()) {
                featureRepo.findAll()
            } else {
                query.features.distinct().map { featureRepo.find(it) }
            }
            features.map { feature ->
                PlaygroundResult(
                    feature = feature,
                    environments = environments.map { environment ->
                        val context = query.context.copy(environment = environment)
                        EnvironmentEvaluation(environment, featureEvaluator.evaluate(feature.name, feature.stateIn(environment), context))
                    },
                )
            }
        }
    }

    private fun evaluate(feature: Feature, environment: String, context: EvaluationContext): EvaluatedFeature {
        val evaluation = featureEvaluator.evaluate(feature.name, feature.stateIn(environment), context)
        return EvaluatedFeature(
            name = feature.name,
            impressionData = feature.impressionData,
            enabled = evaluation.enabled,
            variant = evaluation.variant,
        )
    }

    private fun toClientFeature(feature: Feature, environment: String): ClientFeature {
        val state = feature.stateIn(environment)
        val active = state.strategies.filter { !it.disabled }
        return ClientFeature(
            name = feature.name,
            description = feature.description,
            type = feature.type,
            project = feature.project,
            stale = feature.stale,
            impressionData = feature.impressionData,
            // Only disabled strategies left means nobody matches; SDKs would read an empty list as everyone
            enabled = state.enabled && (state.strategies.isEmpty() || active.isNotEmpty()),
            strategies = if (state.strategies.isEmpty()) listOf(DEFAULT_STRATEGY) else active,
            variants = state.variants,
        )
    }

    // A change becomes visible to SDKs once committed, never before
    private suspend fun <T> change(block: suspend () -> T): T {
        val result = transactions.inTransaction(block)
        snapshots.invalidate()
        return result
    }

    // What the audit log shows for toggle-level changes
    private fun details(feature: Feature): Map<String, Any?> {
        return mapOf(
            "description" to feature.description,
            "type" to feature.type,
            "stale" to feature.stale,
            "impressionData" to feature.impressionData,
        )
    }

    private fun findStrategy(state: FeatureEnvironment, strategyId: UUID): Strategy {
        return state.strategies.firstOrNull { it.id == strategyId }
            ?: throw ResourceMissingException(Strategy::class.java, strategyId.toString())
    }

    companion object {
        const val DEFAULT_PROJECT = "default"
        const val DEFAULT_TYPE = "release"

        // Toggles without strategies are on for everyone, which SDKs know as the default strategy
        val DEFAULT_STRATEGY = Strategy(
            id = UUID(0, 0),
            name = StrategyNames.DEFAULT,
            title = null,
            parameters = emptyMap(),
            constraints = emptyList(),
            variants = emptyList(),
            sortOrder = 0,
            disabled = false,
        )
    }
}
