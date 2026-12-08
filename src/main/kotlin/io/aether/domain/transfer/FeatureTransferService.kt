package io.aether.domain.transfer

import io.aether.domain.Transactions
import io.aether.domain.audit.Actor
import io.aether.domain.audit.AuditAction
import io.aether.domain.audit.AuditLog
import io.aether.domain.audit.AuditTargetType
import io.aether.domain.environment.EnvironmentRepo
import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureEnvironment
import io.aether.domain.feature.FeatureErrorCode
import io.aether.domain.feature.FeatureRepo
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.FeatureSnapshots
import io.aether.domain.feature.Strategy
import io.aether.domain.feature.StrategyRules
import io.aether.domain.feature.Variant
import io.aether.domain.feature.VariantRules
import io.github.ktor_batterypack.core.exception.ErrorCodeException
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.UUID

private val log = LoggerFactory.getLogger(FeatureTransferService::class.java)

private val FEATURE_TYPES = setOf("release", "experiment", "operational", "kill-switch", "permission")

/** Export and import in Unleash's features-batch format, one environment at a time like Unleash. */
@Singleton
class FeatureTransferService(
    private val featureRepo: FeatureRepo,
    private val environmentRepo: EnvironmentRepo,
    private val auditLog: AuditLog,
    private val snapshots: FeatureSnapshots,
    private val transactions: Transactions,
) {

    /** Active toggles, all of them when [names] is empty. */
    suspend fun export(environment: String, names: List<String>): List<Feature> {
        log.info("Exporting {} features from {}", names.size.takeIf { it > 0 } ?: "all", environment)
        return transactions.inTransaction {
            environmentRepo.find(environment)
            if (names.isEmpty()) featureRepo.findAll() else names.distinct().map { featureRepo.find(it) }
        }
    }

    suspend fun validate(import: FeatureImport): ImportReport {
        log.debug("Validating import of {} features into {}", import.features.size, import.environment)
        return transactions.inTransaction {
            plan(import).report
        }
    }

    // All or nothing: a single invalid toggle rejects the whole import
    suspend fun import(import: FeatureImport, actor: Actor): ImportReport {
        log.info("Importing {} features into {}", import.features.size, import.environment)
        val report = transactions.inTransaction {
            val plan = plan(import)
            if (plan.report.errors.isNotEmpty()) {
                throw ErrorCodeException(FeatureErrorCode.IMPORT_INVALID, plan.report.errors.joinToString("; ") { it.message })
            }
            plan.items.forEach { apply(it, import.environment, actor) }
            plan.report
        }
        snapshots.invalidate()
        return report
    }

    private fun plan(import: FeatureImport): ImportPlan {
        environmentRepo.find(import.environment)
        val errors = mutableListOf<ImportIssue>()
        val warnings = mutableListOf<ImportIssue>()
        val items = mutableListOf<PlanItem>()

        val archivedInExport = import.features.filter { it.archived }.map { it.name }
        if (archivedInExport.isNotEmpty()) {
            warnings += ImportIssue("Archived in the export, so not imported", archivedInExport)
        }
        val archivedHere = mutableListOf<String>()
        for (feature in import.features.filter { !it.archived }) {
            val existing = featureRepo.tryFindAny(feature.name)
            if (existing?.archivedAt != null) {
                archivedHere += feature.name
                continue
            }
            if (feature.type !in FEATURE_TYPES) {
                errors += ImportIssue("${feature.name}: unknown type ${feature.type}", listOf(feature.name))
                continue
            }
            if (feature.strategies.any { it.usesSegments }) {
                errors += ImportIssue("${feature.name}: strategies use segments, which Aether doesn't support", listOf(feature.name))
                continue
            }
            val strategies = try {
                feature.strategies.mapIndexed { index, imported ->
                    StrategyRules.build(UUID.randomUUID(), imported.strategy, feature.name, index)
                }
            } catch (e: ErrorCodeException) {
                errors += ImportIssue("${feature.name}: ${e.message}", listOf(feature.name))
                continue
            }
            val variants = try {
                VariantRules.build(feature.variants, allowOverrides = true)
            } catch (e: ErrorCodeException) {
                errors += ImportIssue("${feature.name}: ${e.message}", listOf(feature.name))
                continue
            }
            items += PlanItem(feature, existing, strategies, variants)
        }
        if (archivedHere.isNotEmpty()) {
            errors += ImportIssue("Archived in Aether; restore or delete them first", archivedHere)
        }
        import.skipped.filterValues { it > 0 }.forEach { (kind, count) ->
            warnings += ImportIssue("$count $kind skipped: Aether doesn't support them", emptyList())
        }
        if (import.orphans.isNotEmpty()) {
            warnings += ImportIssue("Strategies or states for toggles missing from the export's features, skipped", import.orphans)
        }

        val currentlyOn = items.filter { it.existing?.isEnabledIn(import.environment) == true }.map { it.feature.name }.toSet()
        return ImportPlan(
            items = items,
            report = ImportReport(
                errors = errors,
                warnings = warnings,
                created = items.filter { it.existing == null }.map { it.feature.name },
                updated = items.filter { it.existing != null }.map { it.feature.name },
                turnedOn = items.filter { it.feature.enabled == true && it.feature.name !in currentlyOn }.map { it.feature.name },
                turnedOff = items.filter { it.feature.enabled == false && it.feature.name in currentlyOn }.map { it.feature.name },
            ),
        )
    }

    private fun apply(item: PlanItem, environment: String, actor: Actor) {
        val now = OffsetDateTime.now()
        val imported = item.feature
        val base = item.existing ?: featureRepo.create(
            Feature(
                name = imported.name,
                project = FeatureService.DEFAULT_PROJECT,
                description = null,
                type = imported.type,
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
        val state = base.stateIn(environment)
        val updated = base.copy(
            description = imported.description?.takeIf { it.isNotBlank() },
            type = imported.type,
            stale = imported.stale,
            impressionData = imported.impressionData,
        ).withState(
            state.copy(enabled = imported.enabled ?: state.enabled, strategies = item.strategies, variants = item.variants),
            now,
        )
        featureRepo.update(updated)
        auditLog.record(
            actor, AuditAction.FEATURE_IMPORTED, AuditTargetType.FEATURE, imported.name,
            environment = environment,
            before = item.existing?.let { snapshot(it, environment) },
            after = snapshot(updated, environment),
        )
    }

    private fun snapshot(feature: Feature, environment: String): Map<String, Any?> {
        val state = feature.stateIn(environment)
        return mapOf(
            "description" to feature.description,
            "type" to feature.type,
            "stale" to feature.stale,
            "impressionData" to feature.impressionData,
            "enabled" to state.enabled,
            "strategies" to state.strategies,
            "variants" to state.variants,
        )
    }

    private data class PlanItem(
        val feature: ImportedFeature,
        val existing: Feature?,
        val strategies: List<Strategy>,
        val variants: List<Variant>,
    )

    private data class ImportPlan(
        val items: List<PlanItem>,
        val report: ImportReport,
    )
}
