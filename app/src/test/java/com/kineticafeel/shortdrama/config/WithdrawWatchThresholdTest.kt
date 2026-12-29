package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Test

class WithdrawWatchThresholdTest {
    @Test
    fun oldConfigModelWithoutStepsAlwaysUsesBaseWatch() {
        // 旧 JSON 解析后两个可选阶梯都使用数据类默认空列表。
        val threshold = WithdrawThreshold(watch = 8)

        assertEquals(WithdrawWatchActivationPolicy(), threshold.watchActivationPolicy)
        // 缺省 postWatchGate 为循环，但 steps 为空，所以旧的无策略配置仍不会生效。
        assertEquals(true, threshold.watchActivationPolicy.postWatchGate.isNextDayCheckInLoop)
        assertEquals(8, threshold.effectiveWatch(realPayoutCount = 0, activationDay = 1))
        assertEquals(8, threshold.effectiveWatch(realPayoutCount = 99, activationDay = 99))
    }

    @Test
    fun postWatchGateDefaultsToLoopAndCanBeExplicitlyDisabled() {
        val defaultPolicy = WithdrawWatchActivationPolicy(
            steps = listOf(WithdrawWatchActivationStep(day = 1, watch = 20)),
        )
        val disabledPolicy = defaultPolicy.copy(
            postWatchGate = WithdrawPostWatchGate(
                type = WithdrawPostWatchGate.TYPE_NONE,
                resetWatchProgressOnCheckIn = false,
            )
        )

        assertEquals(true, defaultPolicy.postWatchGate.isNextDayCheckInLoop)
        assertEquals(true, defaultPolicy.postWatchGate.resetWatchProgressOnCheckIn)
        assertEquals(false, disabledPolicy.postWatchGate.isNextDayCheckInLoop)
    }


    @Test
    fun configuredStepsOverrideBaseAfterMatchingRealPayoutCount() {
        val threshold = WithdrawThreshold(
            watch = 8,
            watchByPayoutNumber = listOf(
                WithdrawWatchStep(payoutNumber = 2, watch = 10),
                WithdrawWatchStep(payoutNumber = 3, watch = 12),
                WithdrawWatchStep(payoutNumber = 4, watch = 14),
            ),
        )

        assertEquals(8, threshold.effectiveWatch(0))
        assertEquals(10, threshold.effectiveWatch(1))
        assertEquals(12, threshold.effectiveWatch(2))
        assertEquals(14, threshold.effectiveWatch(3))
        assertEquals(14, threshold.effectiveWatch(20))
    }

    @Test
    fun activatedWatchPolicyUsesActivationDayAndKeepsLastConfiguredValue() {
        val threshold = WithdrawThreshold(
            watch = 0,
            watchActivationPolicy = WithdrawWatchActivationPolicy(
                steps = listOf(
                    WithdrawWatchActivationStep(day = 1, watch = 20),
                    WithdrawWatchActivationStep(day = 2, watch = 10),
                    WithdrawWatchActivationStep(day = 3, watch = 5),
                    WithdrawWatchActivationStep(day = 7, watch = 1),
                ),
            ),
        )

        assertEquals(20, threshold.effectiveWatch(realPayoutCount = 0, activationDay = 1))
        assertEquals(10, threshold.effectiveWatch(realPayoutCount = 0, activationDay = 2))
        assertEquals(5, threshold.effectiveWatch(realPayoutCount = 0, activationDay = 6))
        assertEquals(1, threshold.effectiveWatch(realPayoutCount = 0, activationDay = 7))
        assertEquals(1, threshold.effectiveWatch(realPayoutCount = 0, activationDay = 99))
    }

    @Test
    fun configuredButNotActivatedWatchPolicyKeepsBaseWatch() {
        val threshold = WithdrawThreshold(
            watch = 6,
            watchActivationPolicy = WithdrawWatchActivationPolicy(
                steps = listOf(WithdrawWatchActivationStep(day = 1, watch = 20)),
            ),
        )

        assertEquals(6, threshold.effectiveWatch(realPayoutCount = 0, activationDay = null))
    }

}
