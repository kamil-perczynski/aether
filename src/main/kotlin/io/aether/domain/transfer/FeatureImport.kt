package io.aether.domain.transfer

import io.aether.domain.feature.StrategyWrite
import io.aether.domain.feature.VariantWrite

/** An Unleash export read for one target environment, grouped per toggle. */
data class FeatureImport(
    val environment: String,
    val features: List<ImportedFeature>,
    // Unleash content Aether doesn't model; reported as warnings and skipped
    val skipped: Map<String, Int>,
    // Strategies or environment states naming toggles missing from `features`
    val orphans: List<String>,
)

data class ImportedFeature(
    val name: String,
    val type: String,
    val description: String?,
    val stale: Boolean,
    val impressionData: Boolean,
    val archived: Boolean,
    /** Null when the export has no state for the environment: the current state is kept. */
    val enabled: Boolean?,
    val strategies: List<ImportedStrategy>,
    val variants: List<VariantWrite>,
)

data class ImportedStrategy(
    val strategy: StrategyWrite,
    val usesSegments: Boolean,
)

data class ImportIssue(
    val message: String,
    val affectedItems: List<String>,
)

data class ImportReport(
    val errors: List<ImportIssue>,
    val warnings: List<ImportIssue>,
    val created: List<String>,
    val updated: List<String>,
    val turnedOn: List<String>,
    val turnedOff: List<String>,
)
