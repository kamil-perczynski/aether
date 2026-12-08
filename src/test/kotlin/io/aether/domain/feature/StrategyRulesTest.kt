package io.aether.domain.feature

import io.aether.domain.constraint
import io.aether.domain.strategyWrite
import io.github.ktor_batterypack.core.exception.ErrorCodeException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID

class StrategyRulesTest {

    @Test
    fun `should fill rollout defaults and tidy list parameters`() {
        // when building a rollout without stickiness and group, and a user list with blanks
        val rollout = StrategyRules.build(UUID.randomUUID(), strategyWrite(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to " 25 ")), "checkout", 0)
        val users = StrategyRules.build(UUID.randomUUID(), strategyWrite(StrategyNames.USER_WITH_ID, mapOf("userIds" to "alice, ,bob,alice")), "checkout", 3)

        // then they get Unleash's defaults: default stickiness and the toggle name as group
        assertThat(rollout.parameters).isEqualTo(mapOf("rollout" to "25", "stickiness" to "default", "groupId" to "checkout"))
        assertThat(users.parameters).isEqualTo(mapOf("userIds" to "alice,bob"))
        assertThat(users.sortOrder).isEqualTo(3)
    }

    @Test
    fun `should reject strategies Unleash would reject`() {
        val cases = listOf(
            strategyWrite("gradualRolloutRandom"),
            strategyWrite(StrategyNames.FLEXIBLE_ROLLOUT, mapOf("rollout" to "101")),
            strategyWrite(StrategyNames.FLEXIBLE_ROLLOUT),
            strategyWrite(StrategyNames.USER_WITH_ID, mapOf("userIds" to " , ")),
            strategyWrite(StrategyNames.REMOTE_ADDRESS),
            strategyWrite(StrategyNames.DEFAULT, constraints = listOf(constraint("country", ConstraintOperator.IN))),
            strategyWrite(StrategyNames.DEFAULT, constraints = listOf(constraint("age", ConstraintOperator.NUM_GT, value = "old"))),
            strategyWrite(StrategyNames.DEFAULT, constraints = listOf(constraint("currentTime", ConstraintOperator.DATE_AFTER, value = "2026-12-01"))),
            strategyWrite(StrategyNames.DEFAULT, constraints = listOf(constraint("version", ConstraintOperator.SEMVER_GT, value = "1.2"))),
        )

        cases.forEach { command ->
            val error = assertThrows<ErrorCodeException> { StrategyRules.build(UUID.randomUUID(), command, "checkout", 0) }
            assertThat(error.errorCode).isEqualTo(FeatureErrorCode.STRATEGY_INVALID)
        }
    }
}
