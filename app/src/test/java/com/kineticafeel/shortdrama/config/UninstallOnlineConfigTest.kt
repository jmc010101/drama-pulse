package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Test

class UninstallOnlineConfigTest {
    @Test
    fun `default threshold is three episodes`() {
        assertEquals(3, UninstallOnlineConfig.DEFAULT_EPISODE_THRESHOLD)
    }

    @Test
    fun `positive remote value is accepted`() {
        assertEquals(12, UninstallOnlineConfig.sanitizeEpisodeThreshold(12))
    }

    @Test
    fun `missing or invalid value falls back`() {
        assertEquals(
            UninstallOnlineConfig.DEFAULT_EPISODE_THRESHOLD,
            UninstallOnlineConfig.sanitizeEpisodeThreshold(0),
        )
        assertEquals(
            UninstallOnlineConfig.DEFAULT_EPISODE_THRESHOLD,
            UninstallOnlineConfig.sanitizeEpisodeThreshold(-1),
        )
    }
}
