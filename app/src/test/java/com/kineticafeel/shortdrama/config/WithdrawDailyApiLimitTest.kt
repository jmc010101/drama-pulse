package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WithdrawDailyApiLimitTest {
    @Test
    fun missingPolicyKeepsLegacyUnlimitedBehavior() {
        val payout = WithdrawPayout(serviceTierIndex = 0)

        assertNull(payout.effectiveDailyApiLimit(userAgeDay = 1))
        assertNull(payout.effectiveDailyApiLimit(userAgeDay = 99))
    }

    @Test
    fun missingDaysAndDaysAfterLastUseLatestConfiguredLimit() {
        val payout = WithdrawPayout(
            serviceTierIndex = 0,
            dailyApiLimitsByAge = listOf(
                WithdrawDailyApiLimit(day = 1, maxCount = 5),
                WithdrawDailyApiLimit(day = 3, maxCount = 2),
            ),
        )

        assertEquals(5, payout.effectiveDailyApiLimit(userAgeDay = 1))
        assertEquals(5, payout.effectiveDailyApiLimit(userAgeDay = 2))
        assertEquals(2, payout.effectiveDailyApiLimit(userAgeDay = 3))
        assertEquals(2, payout.effectiveDailyApiLimit(userAgeDay = 100))
    }

    @Test
    fun zeroLimitCanDisableRealApiPayout() {
        val payout = WithdrawPayout(
            serviceTierIndex = 0,
            dailyApiLimitsByAge = listOf(WithdrawDailyApiLimit(day = 1, maxCount = 0)),
        )

        assertEquals(0, payout.effectiveDailyApiLimit(userAgeDay = 1))
    }
}
