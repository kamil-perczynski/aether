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
        assertThat(evaluator.explain(strategy, "f", EvaluationContext(properties = mapOf("country" to "PL"))).enabled).isTrue()
        assertThat(evaluator.explain(strategy, "f", EvaluationContext(properties = mapOf("country" to "DE"))).enabled).isFalse()
        assertThat(evaluator.explain(strategy(StrategyNames.DEFAULT), "f", EvaluationContext()).enabled).isTrue()
    }

    @Test
    fun `should roll out to the share of users given by rollout`() {
        // given a 30% rollout sticky on userId
        val strategy = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "30", "stickiness" to "userId", "groupId" to "g"))

        // when evaluating many users
        val enabled = (1..10_000).count { evaluator.explain(strategy, "f", EvaluationContext(userId = "user-$it")).enabled }

        // then about 30% are in, and the same users every time
        assertThat(enabled).isBetween(2800, 3200)
        val first = (1..100).map { evaluator.explain(strategy, "f", EvaluationContext(userId = "user-$it")).enabled }
        val again = (1..100).map { evaluator.explain(strategy, "f", EvaluationContext(userId = "user-$it")).enabled }
        assertThat(again).isEqualTo(first)
    }

    @Test
    fun `should use the same buckets as the SDKs`() {
        // given rollouts just around the bucket of user 123 in group gr1, which is 73
        val at73 = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "73", "stickiness" to "userId", "groupId" to "gr1"))
        val at72 = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "72", "stickiness" to "userId", "groupId" to "gr1"))

        // then the user is in at 73% and out at 72%
        assertThat(evaluator.explain(at73, "f", EvaluationContext(userId = "123")).enabled).isTrue()
        assertThat(evaluator.explain(at72, "f", EvaluationContext(userId = "123")).enabled).isFalse()
    }

    @Test
    fun `should handle rollout edges and missing stickiness fields`() {
        val none = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "0"))
        val all = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "100"))
        val byTenant = strategy(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "100", "stickiness" to "tenantId"))

        assertThat(evaluator.explain(none, "f", EvaluationContext(userId = "u")).enabled).isFalse()
        // default stickiness falls back to a random id, so anonymous contexts are still rolled out
        assertThat(evaluator.explain(all, "f", EvaluationContext()).enabled).isTrue()
        assertThat(evaluator.explain(byTenant, "f", EvaluationContext(userId = "u")).enabled).isFalse()
        assertThat(evaluator.explain(byTenant, "f", EvaluationContext(properties = mapOf("tenantId" to "acme"))).enabled).isTrue()
    }

    @Test
    fun `should match user ids, addresses and host names`() {
        val users = strategy(StrategyNames.USER_WITH_ID, mapOf("userIds" to "alice, bob"))
        val addresses = strategy(StrategyNames.REMOTE_ADDRESS, mapOf("IPs" to "10.0.0.1, 192.168.1.0/24, 2001:db8::/32"))
        val hosts = strategy(StrategyNames.APPLICATION_HOSTNAME, mapOf("hostNames" to "WEB-1.example.com"))

        assertThat(evaluator.explain(users, "f", EvaluationContext(userId = "bob")).enabled).isTrue()
        assertThat(evaluator.explain(users, "f", EvaluationContext(userId = "carol")).enabled).isFalse()
        assertThat(evaluator.explain(users, "f", EvaluationContext()).enabled).isFalse()

        assertThat(evaluator.explain(addresses, "f", EvaluationContext(remoteAddress = "10.0.0.1")).enabled).isTrue()
        assertThat(evaluator.explain(addresses, "f", EvaluationContext(remoteAddress = "192.168.1.200")).enabled).isTrue()
        assertThat(evaluator.explain(addresses, "f", EvaluationContext(remoteAddress = "192.168.2.1")).enabled).isFalse()
        assertThat(evaluator.explain(addresses, "f", EvaluationContext(remoteAddress = "2001:db8:1::5")).enabled).isTrue()
        assertThat(evaluator.explain(addresses, "f", EvaluationContext(remoteAddress = "not-an-ip")).enabled).isFalse()

        assertThat(evaluator.explain(hosts, "f", EvaluationContext()).enabled).isTrue()
        assertThat(StrategyEvaluator("web-2").explain(hosts, "f", EvaluationContext()).enabled).isFalse()
    }

    @Test
    fun `should never enable unknown strategies`() {
        assertThat(evaluator.explain(strategy("gradualRolloutRandom"), "f", EvaluationContext()).enabled).isFalse()
    }
}
