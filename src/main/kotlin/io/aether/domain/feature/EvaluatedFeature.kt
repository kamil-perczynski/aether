package io.aether.domain.feature

/** A toggle's configuration in one environment, as server-side SDKs receive it to evaluate themselves. */
data class ClientFeature(
    val name: String,
    val description: String?,
    val type: String,
    val project: String,
    val stale: Boolean,
    val impressionData: Boolean,
    val enabled: Boolean,
    val strategies: List<Strategy>,
    val variants: List<Variant>,
)

/** The toggles of one environment for server-side SDKs, with the snapshot they were taken from. */
data class ClientFeatures(
    val snapshotId: Long,
    val features: List<ClientFeature>,
)

/** A toggle evaluated by Aether for one context, as frontend SDKs receive it. */
data class EvaluatedFeature(
    val name: String,
    val impressionData: Boolean,
    val enabled: Boolean,
    val variant: SelectedVariant,
)

data class SelectedVariant(
    val name: String,
    val enabled: Boolean,
    val payload: VariantPayload?,
) {
    companion object {
        // What Unleash reports when no variant applies; SDKs expect it rather than null
        val DISABLED = SelectedVariant(name = "disabled", enabled = false, payload = null)
    }
}
