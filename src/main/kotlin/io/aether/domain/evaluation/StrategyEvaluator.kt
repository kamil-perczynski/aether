package io.aether.domain.evaluation

import io.aether.domain.feature.Strategy
import io.aether.domain.feature.StrategyNames
import java.net.InetAddress
import java.net.UnknownHostException

private val IPV4_LITERAL = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

/** The Unleash built-in strategies; unknown strategies are never enabled. */
class StrategyEvaluator(private val hostname: String) {

    // Checks every constraint and the parameters even after a failure, so the playground can show all of them
    fun explain(strategy: Strategy, featureName: String, context: EvaluationContext): StrategyEvaluation {
        val constraints = strategy.constraints.map { ConstraintEvaluation(it, ConstraintEvaluator.matches(it, context)) }
        val parametersMatch = matchesStrategy(strategy, featureName, context)
        return StrategyEvaluation(
            strategy = strategy,
            constraints = constraints,
            parametersMatch = parametersMatch,
            enabled = !strategy.disabled && parametersMatch && constraints.all { it.matches },
        )
    }

    private fun matchesStrategy(strategy: Strategy, featureName: String, context: EvaluationContext): Boolean {
        val parameters = strategy.parameters
        return when (strategy.name) {
            StrategyNames.DEFAULT -> true
            StrategyNames.FLEXIBLE_ROLLOUT -> isInRollout(parameters, featureName, context)
            StrategyNames.USER_WITH_ID -> context.userId != null && context.userId in listParameter(parameters["userIds"])
            StrategyNames.REMOTE_ADDRESS -> isAllowedAddress(listParameter(parameters["IPs"]), context.remoteAddress)
            StrategyNames.APPLICATION_HOSTNAME -> listParameter(parameters["hostNames"]).any { it.equals(hostname, ignoreCase = true) }
            else -> false
        }
    }

    private fun isInRollout(parameters: Map<String, String>, featureName: String, context: EvaluationContext): Boolean {
        val rollout = parameters["rollout"]?.trim()?.toIntOrNull() ?: return false
        val groupId = parameters["groupId"]?.takeIf { it.isNotEmpty() } ?: featureName
        val stickinessId = when (val stickiness = parameters["stickiness"]?.takeIf { it.isNotEmpty() } ?: "default") {
            "default" -> context.userId ?: context.sessionId ?: Normalizer.randomId()
            "random" -> Normalizer.randomId()
            else -> context.valueOf(stickiness)
        } ?: return false
        return rollout > 0 && Normalizer.strategyValue(stickinessId, groupId) <= rollout
    }

    private fun isAllowedAddress(allowed: List<String>, remoteAddress: String?): Boolean {
        if (remoteAddress == null) {
            return false
        }
        return allowed.any { it == remoteAddress || isInRange(it, remoteAddress) }
    }

    private fun isInRange(cidr: String, address: String): Boolean {
        val slash = cidr.indexOf('/')
        if (slash < 0) {
            return false
        }
        val network = parseLiteral(cidr.substring(0, slash)) ?: return false
        val candidate = parseLiteral(address) ?: return false
        val prefix = cidr.substring(slash + 1).toIntOrNull() ?: return false
        if (network.size != candidate.size || prefix < 0 || prefix > network.size * 8) {
            return false
        }
        for (bit in 0 until prefix) {
            val mask = 0x80 ushr (bit % 8)
            if ((network[bit / 8].toInt() and mask) != (candidate[bit / 8].toInt() and mask)) {
                return false
            }
        }
        return true
    }

    // Only literals: InetAddress would otherwise resolve host names through DNS
    private fun parseLiteral(text: String): ByteArray? {
        if (!IPV4_LITERAL.matches(text) && !text.contains(':')) {
            return null
        }
        return try {
            InetAddress.getByName(text).address
        } catch (_: UnknownHostException) {
            null
        }
    }

    private fun listParameter(value: String?): List<String> {
        return value.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }
}
