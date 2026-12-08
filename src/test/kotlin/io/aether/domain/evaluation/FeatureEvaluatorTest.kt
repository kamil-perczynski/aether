package io.aether.domain.evaluation

import io.aether.domain.constraint
import io.aether.domain.feature.ConstraintOperator
import io.aether.domain.feature.SelectedVariant
import io.aether.domain.feature.StrategyNames
import io.aether.domain.feature.VariantOverride
import io.aether.domain.feature.VariantPayload
import io.aether.domain.featureEnvironment
import io.aether.domain.strategy
import io.aether.domain.variant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class FeatureEvaluatorTest {

    private val evaluator = FeatureEvaluator()
    private val polish = constraint("country", ConstraintOperator.IN, listOf("PL"))

    @Test
    fun `should be off while disabled whatever the strategies`() {
        val state = featureEnvironment(enabled = false, strategies = listOf(strategy(StrategyNames.DEFAULT)))

        assertThat(evaluator.evaluate("f", state, EvaluationContext())).isEqualTo(
            Evaluation(false, EvaluationReason.ENVIRONMENT_DISABLED, SelectedVariant.DISABLED, VariantSource.NONE, emptyList())
        )
    }

    @Test
    fun `should be on for everyone without strategies`() {
        assertThat(evaluator.evaluate("f", featureEnvironment(), EvaluationContext()).enabled).isTrue()
    }

    @Test
    fun `should be on when any active strategy matches`() {
        // given a disabled catch-all strategy and an active one for Poland
        val state = featureEnvironment(
            strategies = listOf(
                strategy(StrategyNames.DEFAULT, disabled = true, sortOrder = 0),
                strategy(StrategyNames.DEFAULT, constraints = listOf(polish), sortOrder = 1),
            )
        )

        // then only Poland gets it: disabled strategies never match
        assertThat(evaluator.evaluate("f", state, EvaluationContext(properties = mapOf("country" to "PL"))).enabled).isTrue()
        assertThat(evaluator.evaluate("f", state, EvaluationContext(properties = mapOf("country" to "DE"))).enabled).isFalse()
    }

    @Test
    fun `should prefer variants of the matching strategy over toggle variants`() {
        // given toggle variant "blue" and a Polish strategy with variant "red" before a catch-all
        val state = featureEnvironment(
            strategies = listOf(
                strategy(StrategyNames.DEFAULT, constraints = listOf(polish), variants = listOf(variant("red", 1000)), sortOrder = 0),
                strategy(StrategyNames.DEFAULT, sortOrder = 1),
            ),
            variants = listOf(variant("blue", 1000, payload = VariantPayload("string", "b"))),
        )

        // then Poland gets red from its strategy, others get the toggle's blue
        assertThat(evaluator.evaluate("f", state, EvaluationContext(properties = mapOf("country" to "PL"))).variant.name).isEqualTo("red")
        assertThat(evaluator.evaluate("f", state, EvaluationContext(userId = "u")).variant)
            .isEqualTo(SelectedVariant("blue", true, VariantPayload("string", "b")))
    }

    @Test
    fun `should split users between variants by weight and keep them sticky`() {
        // given a 20/80 split
        val state = featureEnvironment(variants = listOf(variant("a", 200), variant("b", 800)))

        // when evaluating many users twice
        val first = (1..5000).map { evaluator.evaluate("f", state, EvaluationContext(userId = "u$it")).variant.name }
        val second = (1..5000).map { evaluator.evaluate("f", state, EvaluationContext(userId = "u$it")).variant.name }

        // then about a fifth get a, and each user keeps their variant
        assertThat(first.count { it == "a" }).isBetween(850, 1150)
        assertThat(second).isEqualTo(first)
    }

    @Test
    fun `should give overridden contexts their variant`() {
        // given variant b forced for user vip
        val state = featureEnvironment(
            variants = listOf(variant("a", 1000), variant("b", 0, overrides = listOf(VariantOverride("userId", listOf("vip"))))),
        )

        assertThat(evaluator.evaluate("f", state, EvaluationContext(userId = "vip")).variant.name).isEqualTo("b")
        assertThat(evaluator.evaluate("f", state, EvaluationContext(userId = "other")).variant.name).isEqualTo("a")
    }

    @Test
    fun `should explain every strategy and constraint`() {
        // given an inactive catch-all, a Polish rollout to everyone with variants, and a user list
        val inactive = strategy(StrategyNames.DEFAULT, disabled = true, sortOrder = 0)
        val rollout = strategy(
            StrategyNames.FLEXIBLE_ROLLOUT,
            parameters = mapOf("rollout" to "100"),
            constraints = listOf(polish, constraint("plan", ConstraintOperator.IN, listOf("pro"))),
            variants = listOf(variant("red", 1000)),
            sortOrder = 1,
        )
        val users = strategy(StrategyNames.USER_WITH_ID, parameters = mapOf("userIds" to "alice"), sortOrder = 2)
        val state = featureEnvironment(strategies = listOf(users, inactive, rollout))

        // when alice from Poland on the free plan asks
        val evaluation = evaluator.evaluate("f", state, EvaluationContext(userId = "alice", properties = mapOf("country" to "PL", "plan" to "free")))

        // then the user list matched, and each strategy says why it did or didn't
        assertThat(evaluation.enabled).isTrue()
        assertThat(evaluation.reason).isEqualTo(EvaluationReason.STRATEGY_MATCHED)
        assertThat(evaluation.variantSource).isEqualTo(VariantSource.NONE)
        assertThat(evaluation.strategies.map { it.strategy.id }).containsExactly(inactive.id, rollout.id, users.id)
        assertThat(evaluation.strategies.map { it.enabled }).containsExactly(false, false, true)
        assertThat(evaluation.strategies[0].parametersMatch).isTrue()
        assertThat(evaluation.strategies[1].parametersMatch).isTrue()
        assertThat(evaluation.strategies[1].constraints.map { it.matches }).containsExactly(true, false)
    }

    @Test
    fun `should tell where the variant came from`() {
        // given toggle variants and a Polish strategy with its own variants, before a catch-all
        val state = featureEnvironment(
            strategies = listOf(
                strategy(StrategyNames.DEFAULT, constraints = listOf(polish), variants = listOf(variant("red", 1000)), sortOrder = 0),
                strategy(StrategyNames.DEFAULT, sortOrder = 1),
            ),
            variants = listOf(variant("blue", 1000)),
        )

        // then Poland's variant comes from the strategy, everyone else's from the toggle
        assertThat(evaluator.evaluate("f", state, EvaluationContext(properties = mapOf("country" to "PL"))).variantSource).isEqualTo(VariantSource.STRATEGY)
        assertThat(evaluator.evaluate("f", state, EvaluationContext()).variantSource).isEqualTo(VariantSource.FEATURE)
        assertThat(evaluator.evaluate("f", featureEnvironment(strategies = listOf(strategy(StrategyNames.USER_WITH_ID, mapOf("userIds" to "x")))), EvaluationContext()).reason)
            .isEqualTo(EvaluationReason.NO_STRATEGY_MATCHED)
        assertThat(evaluator.evaluate("f", featureEnvironment(), EvaluationContext()).reason).isEqualTo(EvaluationReason.NO_STRATEGIES)
    }
}
