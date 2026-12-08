package io.aether.domain.evaluation

import io.aether.domain.feature.FeatureEnvironment
import io.aether.domain.feature.SelectedVariant
import io.aether.domain.feature.Strategy
import org.koin.core.annotation.Singleton
import java.net.InetAddress

data class Evaluation(
    val enabled: Boolean,
    val variant: SelectedVariant,
)

/** Evaluates a toggle the way Unleash SDKs do, for frontend SDKs that can't evaluate themselves. */
@Singleton
class FeatureEvaluator {

    // applicationHostname compares against this host, as the Unleash frontend API does
    private val strategyEvaluator = StrategyEvaluator(localHostname())

    fun evaluate(featureName: String, state: FeatureEnvironment, context: EvaluationContext): Evaluation {
        if (!state.enabled) {
            return Evaluation(enabled = false, variant = SelectedVariant.DISABLED)
        }
        // No strategies means on for everyone, like the default strategy SDKs receive for it
        if (state.strategies.isEmpty()) {
            return Evaluation(enabled = true, variant = VariantSelector.select(state.variants, featureName, context))
        }

        val matched = state.strategies
            .filter { !it.disabled }
            .sortedBy { it.sortOrder }
            .firstOrNull { strategyEvaluator.isEnabled(it, featureName, context) }
            ?: return Evaluation(enabled = false, variant = SelectedVariant.DISABLED)

        return Evaluation(enabled = true, variant = selectVariant(featureName, matched, state, context))
    }

    // Variants on the matching strategy win over the toggle's own variants
    private fun selectVariant(featureName: String, strategy: Strategy, state: FeatureEnvironment, context: EvaluationContext): SelectedVariant {
        if (strategy.variants.isEmpty()) {
            return VariantSelector.select(state.variants, featureName, context)
        }
        val groupId = strategy.parameters["groupId"]?.takeIf { it.isNotEmpty() } ?: featureName
        return VariantSelector.select(strategy.variants, groupId, context)
    }

    private fun localHostname(): String {
        return System.getenv("HOSTNAME")?.takeIf { it.isNotBlank() }
            ?: runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("localhost")
    }
}
