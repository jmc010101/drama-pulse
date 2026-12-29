package com.kineticafeel.shortdrama.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPreloadPolicyTest {
    private val maxBytes = 4L * 1024 * 1024

    @Test fun backgroundStopsPreloadEvenWhenAdFlagRemainsSet() {
        assertFalse(VideoPreloadPolicy.isVisible(true, false, false, false, true))
        assertTrue(VideoPreloadPolicy.isVisible(true, false, true, false, true))
    }

    @Test fun pipContinuesButCoveredOrUnselectedScreenNeverPreloads() {
        assertTrue(VideoPreloadPolicy.isVisible(true, false, false, true, false))
        assertFalse(VideoPreloadPolicy.isVisible(false, true, true, true, true))
        assertFalse(VideoPreloadPolicy.isVisible(true, false, true, false, false))
    }

    @Test fun bufferingAlwaysYieldsEvenWithOldBufferedBytes() {
        assertEquals(0, VideoPreloadPolicy.budget(60_000, 1f, true, true, maxBytes))
    }

    @Test fun insufficientBufferYieldsAndHealthyBufferUsesTwoStages() {
        assertEquals(0, VideoPreloadPolicy.budget(7_999, 1f, false, false, maxBytes))
        assertEquals(512L * 1024, VideoPreloadPolicy.budget(8_000, 1f, false, false, maxBytes))
        assertEquals(maxBytes, VideoPreloadPolicy.budget(20_000, 1f, false, false, maxBytes))
    }

    @Test fun hysteresisAvoidsCancellingAtEverySmallBufferFluctuation() {
        assertEquals(maxBytes, VideoPreloadPolicy.budget(19_000, 1f, false, false, maxBytes, maxBytes))
        assertEquals(512L * 1024, VideoPreloadPolicy.budget(11_000, 1f, false, false, maxBytes, maxBytes))
        assertEquals(512L * 1024, VideoPreloadPolicy.budget(5_000, 1f, false, false, maxBytes, 512L * 1024))
        assertEquals(0, VideoPreloadPolicy.budget(3_999, 1f, false, false, maxBytes, 512L * 1024))
        assertEquals(0, VideoPreloadPolicy.budget(60_000, 1f, true, false, maxBytes, maxBytes))
    }

    @Test fun doubleSpeedRequiresTwiceTheMediaBuffer() {
        assertEquals(0, VideoPreloadPolicy.budget(15_999, 2f, false, false, maxBytes))
        assertEquals(512L * 1024, VideoPreloadPolicy.budget(16_000, 2f, false, false, maxBytes))
        assertEquals(maxBytes, VideoPreloadPolicy.budget(40_000, 2f, false, false, maxBytes))
    }

    @Test fun fullyBufferedShortVideoCanPreloadNextWithoutReachingTimeThreshold() {
        assertEquals(maxBytes, VideoPreloadPolicy.budget(2_000, 1f, false, true, maxBytes))
    }

    @Test fun firstStageNeverExceedsRequestedBudget() {
        assertEquals(100, VideoPreloadPolicy.budget(8_000, 1f, false, false, 100))
    }

    @Test fun usedBytesCountOnlyOverlappingRangesAndOnlyOnce() {
        val ledger = PreloadRangeLedger()
        ledger.add("a", 100, 100)
        assertEquals(0, ledger.consume("b", 0, 300))
        assertEquals(0, ledger.consume("a", 0, 100))
        assertEquals(25, ledger.consume("a", 125, 25))
        assertEquals(0, ledger.consume("a", 125, 25))
        assertEquals(75, ledger.consume("a", 0, 300))
        assertEquals(0, ledger.consume("a", 0, 300))
    }

    @Test fun repeatedAndOverlappingPreloadsDoNotDoubleCountUsage() {
        val ledger = PreloadRangeLedger()
        ledger.add("a", 100, 100)
        ledger.add("a", 150, 100)
        ledger.add("a", 250, 50)
        assertEquals(200, ledger.consume("a", 0, 400))
    }

    @Test fun usageBookkeepingIsBounded() {
        val ledger = PreloadRangeLedger(maxKeys = 2)
        ledger.add("old", 0, 100)
        ledger.add("b", 0, 100)
        ledger.add("c", 0, 100)
        assertEquals(0, ledger.consume("old", 0, 100))
        assertEquals(100, ledger.consume("c", 0, 100))
    }
}
