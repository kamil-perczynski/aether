package io.aether.domain.evaluation

import io.aether.domain.feature.SelectedVariant
import io.aether.domain.feature.Variant

/** Variant selection with the hashing and override rules of the Unleash SDKs. */
object VariantSelector {

    fun select(variants: List<Variant>, groupId: String, context: EvaluationContext): SelectedVariant {
        val totalWeight = variants.sumOf { it.weight }
        if (totalWeight <= 0) {
            return SelectedVariant.DISABLED
        }

        val overridden = variants.firstOrNull { variant ->
            variant.overrides.any { context.valueOf(it.contextName) in it.values }
        }
        if (overridden != null) {
            return toSelected(overridden)
        }

        val target = Normalizer.variantValue(stickinessId(variants.first().stickiness, context), groupId, totalWeight)
        var counter = 0
        for (variant in variants) {
            if (variant.weight == 0) {
                continue
            }
            counter += variant.weight
            if (counter >= target) {
                return toSelected(variant)
            }
        }
        return SelectedVariant.DISABLED
    }

    private fun stickinessId(stickiness: String, context: EvaluationContext): String {
        if (stickiness != "default") {
            return context.valueOf(stickiness) ?: Normalizer.randomId()
        }
        return context.userId?.takeIf { it.isNotEmpty() }
            ?: context.sessionId?.takeIf { it.isNotEmpty() }
            ?: context.remoteAddress?.takeIf { it.isNotEmpty() }
            ?: Normalizer.randomId()
    }

    private fun toSelected(variant: Variant): SelectedVariant {
        return SelectedVariant(name = variant.name, enabled = true, payload = variant.payload)
    }
}
