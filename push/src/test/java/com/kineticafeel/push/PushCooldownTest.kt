package com.kineticafeel.push

import org.junit.Assert.assertEquals
import org.junit.Test

class PushCooldownTest {
    @Test
    fun sharedCooldownBlocksUntilTheConfiguredIntervalEnds() {
        val lastShown = 1_000L

        assertEquals(300_000L, pushCooldownRemainingMillis(lastShown, lastShown, 300L))
        assertEquals(1L, pushCooldownRemainingMillis(lastShown, lastShown + 299_999L, 300L))
        assertEquals(0L, pushCooldownRemainingMillis(lastShown, lastShown + 300_000L, 300L))
    }

    @Test
    fun disabledOrInvalidCooldownDoesNotBlock() {
        assertEquals(0L, pushCooldownRemainingMillis(1_000L, 1_000L, 0L))
        assertEquals(0L, pushCooldownRemainingMillis(Long.MIN_VALUE, 1_000L, 300L))
        assertEquals(0L, pushCooldownRemainingMillis(2_000L, 1_000L, 300L))
    }
}
