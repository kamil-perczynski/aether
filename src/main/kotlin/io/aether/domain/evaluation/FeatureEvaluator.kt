package io.aether.domain.evaluation

import io.aether.domain.feature.Constraint
import io.aether.domain.feature.FeatureEnvironment
import io.aether.domain.feature.SelectedVariant
import io.aether.domain.feature.Strategy
import org.koin.core.annotation.Singleton
import java.net.InetAddress

data class Evaluation(
    val enabled: Boolean,
    val reason: EvaluationReason,
    val variant: SelectedVariant,
    val variantSource: VariantSource,
    val strategies: List<StrategyEvaluation>,
)

data class StrategyEvaluation(
    val strategy: Strategy,
    val constraints: List<ConstraintEvaluation>,
    val parametersMatch: Boolean,
    // False for inactive strategies, whatever their constraints and parameters say
    val enabled: Boolean,
)

data class ConstraintEvaluation(
    val constraint: Constraint,
    val matches: Boolean,
)

enum class EvaluationReason {
    ENVIRONMENT_DISABLED,
    NO_STRATEGIES,
    STRATEGY_MATCHED,
    NO_STRATEGY_MATCHED,
}

enum class VariantSource {
    NONE,
    STRATEGY,
    FEATURE,
}

/** Evaluates a toggle the way Unleash SDKs do, for frontend SDKs that can't evaluate themselves. */
@Singleton
class FeatureEvaluator {

    // applicationHostname compares against this host, as the Unleash frontend API does
    private val strategyEvaluator = StrategyEvaluator(localHostname())

    fun evaluate(featureName: String, state: FeatureEnvironment, context: EvaluationContext): Evaluation {
        if (!state.enabled) {
            return off(EvaluationReason.ENVIRONMENT_DISABLED, emptyList())
        }
        // No strategies means on for everyone, like the default strategy SDKs receive for it
        if (state.strategies.isEmpty()) {
            return on(EvaluationReason.NO_STRATEGIES, featureName, null, state, context, emptyList())
        }

        val strategies = state.strategies
            .sortedBy { it.sortOrder }
            .map { strategyEvaluator.explain(it, featureName, context) }
        // The first match in order decides the variant, as in the SDKs
        val matched = strategies.firstOrNull { it.enabled }
            ?: return off(EvaluationReason.NO_STRATEGY_MATCHED, strategies)
        return on(EvaluationReason.STRATEGY_MATCHED, featureName, matched.strategy, state, context, strategies)
    }

    private fun off(reason: EvaluationReason, strategies: List<StrategyEvaluation>): Evaluation {
        return Evaluation(
            enabled = false,
            reason = reason,
            variant = SelectedVariant.DISABLED,
            variantSource = VariantSource.NONE,
            strategies = strategies,
        )
    }

    // Variants on the matching strategy win over the toggle's own variants
    private fun on(
        reason: EvaluationReason,
        featureName: String,
        strategy: Strategy?,
        state: FeatureEnvironment,
        context: EvaluationContext,
        strategies: List<StrategyEvaluation>,
    ): Evaluation {
        val fromStrategy = strategy != null && strategy.variants.isNotEmpty()
        val variant = if (fromStrategy) {
            val groupId = strategy.parameters["groupId"]?.takeIf { it.isNotEmpty() } ?: featureName
            VariantSelector.select(strategy.variants, groupId, context)
        } else {
            VariantSelector.select(state.variants, featureName, context)
        }
        val source = when {
            !variant.enabled -> VariantSource.NONE
            fromStrategy -> VariantSource.STRATEGY
            else -> VariantSource.FEATURE
        }
        return Evaluation(enabled = true, reason = reason, variant = variant, variantSource = source, strategies = strategies)
    }

    private fun localHostname(): String {
        return System.getenv("HOSTNAME")?.takeIf { it.isNotBlank() }
            ?: runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("localhost")
    }
}
