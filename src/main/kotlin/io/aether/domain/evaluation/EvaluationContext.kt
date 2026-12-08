package io.aether.domain.evaluation

/** The Unleash context: who is asking, used by strategies, constraints and variant stickiness. */
data class EvaluationContext(
    val userId: String? = null,
    val sessionId: String? = null,
    val remoteAddress: String? = null,
    val environment: String? = null,
    val appName: String? = null,
    val currentTime: String? = null,
    val properties: Map<String, String> = emptyMap(),
) {
    // Standard fields first; any other name is a custom property, as in the Unleash SDKs
    fun valueOf(field: String): String? {
        val value = when (field) {
            "userId" -> userId
            "sessionId" -> sessionId
            "remoteAddress" -> remoteAddress
            "environment" -> environment
            "appName" -> appName
            "currentTime" -> currentTime
            else -> properties[field]
        }
        return value?.takeIf { it.isNotEmpty() }
    }
}
