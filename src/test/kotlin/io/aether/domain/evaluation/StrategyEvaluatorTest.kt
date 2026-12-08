package io.aether.domain.evaluation

import io.aether.domain.constraint
import io.aether.domain.feature.ConstraintOperator
import io.aether.domain.feature.StrategyNames
import io.aether.domain.strategy
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class StrategyEvaluatorTest {

    private val evaluator = StrategyEvaluator(hostname = "web-1.example.com")

    @Test
    fun `should enable default for everyone unless a constraint fails`() {
        // given a default strategy limited to Poland
        val strategy = strategy(StrategyNames.DEFAULT, constraints = listOf(constraint("country", ConstraintOperator.IN, listOf("PL"))))

        // then only Polish contexts match
        assertThat(evaluator.isEnabled(strategy, "f", EvaluationContext(properties = mapOf("country" to "PL")))).isTrue()
        assertThat(evaluator.isEnabled(strategy, "f", EvaluationContext(properties = mapOf("country" to "DE")))).isFalse()
        assertThat(evaluator.isEnabled(strategy(StrategyNames.DEFAULT), "f", EvaluationContext())).isTrue()
    }

    @Test
    fun `should roll out to the share of users given by rollout`() {
        // given a 30% rollout sticky on userId
        val strategy = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "30", "stickiness" to "userId", "groupId" to "g"))

        // when evaluating many users
        val enabled = (1..10_000).count { evaluator.isEnabled(strategy, "f", EvaluationContext(userId = "user-$it")) }

        // then about 30% are in, and the same users every time
        assertThat(enabled).isBetween(2800, 3200)
        val first = (1..100).map { evaluator.isEnabled(strategy, "f", EvaluationContext(userId = "user-$it")) }
        val again = (1..100).map { evaluator.isEnabled(strategy, "f", EvaluationContext(userId = "user-$it")) }
        assertThat(again).isEqualTo(first)
    }

    @Test
    fun `should use the same buckets as the SDKs`() {
        // given rollouts just around the bucket of user 123 in group gr1, which is 73
        val at73 = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "73", "stickiness" to "userId", "groupId" to "gr1"))
        val at72 = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "72", "stickiness" to "userId", "groupId" to "gr1"))

        // then the user is in at 73% and out at 72%
        assertThat(evaluator.isEnabled(at73, "f", EvaluationContext(userId = "123"))).isTrue()
        assertThat(evaluator.isEnabled(at72, "f", EvaluationContext(userId = "123"))).isFalse()
    }

    @Test
    fun `should handle rollout edges and missing stickiness fields`() {
        val none = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "0"))
        val all = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "100"))
        val byTenant = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "100", "stickiness" to "tenantId"))

        assertThat(evaluator.isEnabled(none, "f", EvaluationContext(userId = "u"))).isFalse()
        // default stickiness falls back to a random id, so anonymous contexts are still rolled out
        assertThat(evaluator.isEnabled(all, "f", EvaluationContext())).isTrue()
        assertThat(evaluator.isEnabled(byTenant, "f", EvaluationContext(userId = "u"))).isFalse()
        assertThat(evaluator.isEnabled(byTenant, "f", EvaluationContext(properties = mapOf("tenantId" to "acme")))).isTrue()
    }

    @Test
    fun `should match user ids, addresses and host names`() {
        val users = strategy(StrategyNames.USER_WITH_ID, mapOf("userIds" to "alice, bob"))
        val addresses = strategy(StrategyNames.REMOTE_ADDRESS, mapOf("IPs" to "10.0.0.1, 192.168.1.0/24, 2001:db8::/32"))
        val hosts = strategy(StrategyNames.APPLICATION_HOSTNAME, mapOf("hostNames" to "WEB-1.example.com"))

        assertThat(evaluator.isEnabled(users, "f", EvaluationContext(userId = "bob"))).isTrue()
        assertThat(evaluator.isEnabled(users, "f", EvaluationContext(userId = "carol"))).isFalse()
        assertThat(evaluator.isEnabled(users, "f", EvaluationContext())).isFalse()

        assertThat(evaluator.isEnabled(addresses, "f", EvaluationContext(remoteAddress = "10.0.0.1"))).isTrue()
        assertThat(evaluator.isEnabled(addresses, "f", EvaluationContext(remoteAddress = "192.168.1.200"))).isTrue()
        assertThat(evaluator.isEnabled(addresses, "f", EvaluationContext(remoteAddress = "192.168.2.1"))).isFalse()
        assertThat(evaluator.isEnabled(addresses, "f", EvaluationContext(remoteAddress = "2001:db8:1::5"))).isTrue()
        assertThat(evaluator.isEnabled(addresses, "f", EvaluationContext(remoteAddress = "not-an-ip"))).isFalse()

        assertThat(evaluator.isEnabled(hosts, "f", EvaluationContext())).isTrue()
        assertThat(StrategyEvaluator("web-2").isEnabled(hosts, "f", EvaluationContext())).isFalse()
    }

    @Test
    fun `should never enable unknown strategies`() {
        assertThat(evaluator.isEnabled(strategy("gradualRolloutRandom"), "f", EvaluationContext())).isFalse()
    }
}
