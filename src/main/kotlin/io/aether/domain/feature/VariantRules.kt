package io.aether.domain.feature

import io.github.ktor_batterypack.core.exception.ErrorCodeException
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

/** Checks variants and spreads the variable weights, as the Unleash server does before SDKs see them. */
object VariantRules {

    const val TOTAL_WEIGHT = 1000

    private val PAYLOAD_TYPES = setOf("string", "json", "csv", "number")
    private val jsonMapper = JsonMapper.builder().build()

    fun build(commands: List<VariantWrite>, allowOverrides: Boolean): List<Variant> {
        if (commands.isEmpty()) {
            return emptyList()
        }
        val names = commands.map { it.name.trim() }
        if (names.any { it.isEmpty() }) {
            invalid("every variant needs a name")
        }
        if (names.toSet().size != names.size) {
            invalid("variant names must be unique")
        }
        if (!allowOverrides && commands.any { it.overrides.isNotEmpty() }) {
            invalid("overrides are only supported on toggle variants, not on strategy variants")
        }
        commands.forEach(::checkPayload)

        val fixed = commands.filter { it.weightType == WeightType.FIX }
        fixed.forEach {
            if (it.weight == null || it.weight !in 0..TOTAL_WEIGHT) {
                invalid("fixed variant ${it.name} needs a weight between 0 and $TOTAL_WEIGHT")
            }
        }
        val fixedTotal = fixed.sumOf { it.weight!! }
        val variableCount = commands.size - fixed.size
        if (variableCount == 0 && fixedTotal != TOTAL_WEIGHT) {
            invalid("fixed weights add up to ${fixedTotal / 10.0}%, they must add up to 100%")
        }
        // Fixed weights may take everything: Unleash then gives the variable variants 0, a way to park them
        if (variableCount > 0 && fixedTotal > TOTAL_WEIGHT) {
            invalid("fixed weights add up to ${fixedTotal / 10.0}%, more than 100%")
        }

        // Like Unleash, the first variable variants take the remainder so the total is exactly 1000
        val share = if (variableCount > 0) (TOTAL_WEIGHT - fixedTotal) / variableCount else 0
        var remainder = if (variableCount > 0) (TOTAL_WEIGHT - fixedTotal) % variableCount else 0
        val stickiness = commands.first().stickiness?.trim()?.takeIf { it.isNotEmpty() } ?: "default"
        return commands.map { command ->
            val weight = if (command.weightType == WeightType.FIX) {
                command.weight!!
            } else {
                share + if (remainder-- > 0) 1 else 0
            }
            Variant(
                name = command.name.trim(),
                weight = weight,
                weightType = command.weightType,
                // SDKs read stickiness from the first variant only; keeping them equal avoids surprises
                stickiness = stickiness,
                payload = command.payload,
                overrides = command.overrides
                    .map { it.copy(contextName = it.contextName.trim(), values = it.values.map(String::trim).filter(String::isNotEmpty)) }
                    .filter { it.contextName.isNotEmpty() && it.values.isNotEmpty() },
            )
        }
    }

    private fun checkPayload(command: VariantWrite) {
        val payload = command.payload ?: return
        if (payload.type !in PAYLOAD_TYPES) {
            invalid("payload of ${command.name} must be one of ${PAYLOAD_TYPES.joinToString()}")
        }
        if (payload.value.isBlank()) {
            invalid("payload of ${command.name} is empty")
        }
        if (payload.type == "number" && payload.value.trim().toBigDecimalOrNull() == null) {
            invalid("payload of ${command.name} is not a number")
        }
        if (payload.type == "json") {
            try {
                jsonMapper.readTree(payload.value)
            } catch (_: JacksonException) {
                invalid("payload of ${command.name} is not valid JSON")
            }
        }
    }

    private fun invalid(reason: String): Nothing {
        throw ErrorCodeException(FeatureErrorCode.VARIANTS_INVALID, reason)
    }
}
