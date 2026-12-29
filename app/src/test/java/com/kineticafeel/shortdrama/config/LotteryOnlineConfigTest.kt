package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Test

class LotteryOnlineConfigTest {

    @Test
    fun `negative value is bounded to zero`() {
        assertEquals(0, LotteryOnlineConfig.sanitizeNextWatchThreshold(-1))
        assertEquals(0, LotteryOnlineConfig.sanitizeNextWatchThreshold(Long.MIN_VALUE))
    }

    @Test
    fun `zero and positive values become next watch threshold`() {
        assertEquals(0, LotteryOnlineConfig.sanitizeNextWatchThreshold(0))
        assertEquals(2, LotteryOnlineConfig.sanitizeNextWatchThreshold(2))
        assertEquals(5, LotteryOnlineConfig.sanitizeNextWatchThreshold(5))
        assertEquals(20, LotteryOnlineConfig.sanitizeNextWatchThreshold(20))
    }

    @Test
    fun `oversized values are safely bounded`() {
        assertEquals(Int.MAX_VALUE, LotteryOnlineConfig.sanitizeNextWatchThreshold(Long.MAX_VALUE))
    }
}
