package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackBackHomeInterstitialConfigTest {

    @Test
    fun `missing and invalid intervals default to two`() {
        assertEquals(2, PlaybackBackHomeInterstitialConfig.sanitizeInterval(null))
        assertEquals(2, PlaybackBackHomeInterstitialConfig.sanitizeInterval(-1))
        assertEquals(2, PlaybackBackHomeInterstitialConfig.sanitizeInterval(Long.MAX_VALUE))
    }

    @Test
    fun `zero disables the interstitial`() {
        assertEquals(0, PlaybackBackHomeInterstitialConfig.sanitizeInterval(0))
        assertFalse(PlaybackBackHomeInterstitialConfig.shouldTrigger(returnCount = 1, interval = 0))
        assertFalse(PlaybackBackHomeInterstitialConfig.shouldTrigger(returnCount = 2, interval = 0))
    }

    @Test
    fun `positive intervals are retained`() {
        assertEquals(1, PlaybackBackHomeInterstitialConfig.sanitizeInterval(1))
        assertEquals(5, PlaybackBackHomeInterstitialConfig.sanitizeInterval(5))
    }

    @Test
    fun `interstitial triggers on every configured interval`() {
        assertFalse(PlaybackBackHomeInterstitialConfig.shouldTrigger(returnCount = 1, interval = 2))
        assertTrue(PlaybackBackHomeInterstitialConfig.shouldTrigger(returnCount = 2, interval = 2))
        assertFalse(PlaybackBackHomeInterstitialConfig.shouldTrigger(returnCount = 3, interval = 2))
        assertTrue(PlaybackBackHomeInterstitialConfig.shouldTrigger(returnCount = 4, interval = 2))
    }
}
