package io.aether.domain.feature

import io.aether.domain.evaluation.Evaluation
import io.aether.domain.evaluation.EvaluationContext

data class PlaygroundQuery(
    // Empty means all
    val environments: List<String>,
    val features: List<String>,
    val context: EvaluationContext,
)

data class PlaygroundResult(
    val feature: Feature,
    val environments: List<EnvironmentEvaluation>,
)

data class EnvironmentEvaluation(
    val environment: String,
    val evaluation: Evaluation,
)
