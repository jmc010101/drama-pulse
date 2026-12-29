package com.kineticafeel.shortdrama.ui.screens.player

import org.junit.Assert.*
import org.junit.Test
import com.kineticafeel.shortdrama.data.formatDramaCount

class EffectivePlayTrackerTest {
    @Test fun onlyActualPlayingTimeCountsAcrossPauseAndBuffering() {
        val tracker = EffectivePlayTracker()
        assertFalse(tracker.update(0, true))
        assertFalse(tracker.update(1_000, false))
        assertFalse(tracker.update(100_000, false))
        assertFalse(tracker.update(110_000, true))
        assertFalse(tracker.update(111_999, true))
        assertTrue(tracker.update(112_000, true))
        assertFalse(tracker.update(130_000, true))
    }
    @Test fun resumeOrSeekPositionCannotTriggerReportAndVisitsStartFresh() {
        val tracker = EffectivePlayTracker()
        // Starting from a resumed media position doesn't enter the wall-time counter.
        assertFalse(tracker.update(900_000, false))
        assertFalse(tracker.update(950_000, true))
        assertFalse(tracker.update(950_250, true))
        assertTrue(tracker.update(953_000, false))
        assertFalse(tracker.update(960_000, true))
        assertFalse(EffectivePlayTracker().update(960_000, true))
    }
    @Test fun countFormattingPreservesZeroAndDoesNotInventLegacyCounts() {
        assertEquals("—", formatDramaCount(null))
        assertEquals("0", formatDramaCount(0))
        assertEquals("999", formatDramaCount(999))
        assertEquals("5.5k", formatDramaCount(5_500))
        assertEquals("999.9k", formatDramaCount(999_999))
        assertEquals("1M", formatDramaCount(1_000_000))
    }
}
