package com.kineticafeel.shortdrama.data.economy

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OkSpinTimerTest {
    @Test
    fun remainingSecondsRoundsUpAndExcludesPausedTime() {
        var elapsed = 0L
        val timer = OkSpinTimer { elapsed }
        timer.setVisible(true)
        assertEquals(30L, timer.remainingSeconds(30_000L))

        timer.onListOpened()
        elapsed = 29_999L
        assertEquals(1L, timer.remainingSeconds(30_000L))

        timer.setVisible(false)
        elapsed += 5_000L
        assertEquals(1L, timer.remainingSeconds(30_000L))

        timer.setVisible(true)
        elapsed += 1L
        assertEquals(0L, timer.remainingSeconds(30_000L))
        elapsed += 1_000L
        assertEquals(0L, timer.remainingSeconds(30_000L))
    }

    @Test
    fun foregroundTimeKeepsCountingAfterTheListFirstOpens() {
        var elapsed = 75_000L
        val timer = OkSpinTimer { elapsed }
        timer.setVisible(true)
        elapsed += 50_000
        assertEquals(0L, timer.elapsedMillis())
        timer.onListOpened()
        elapsed += 9_000
        timer.setVisible(false)
        elapsed += 70_000
        timer.setVisible(true)
        elapsed += 3_000
        assertEquals(12_000L, timer.elapsedMillis())
        elapsed += 8_000
        timer.onListOpened()
        elapsed += 5_000
        assertEquals(25_000L, timer.elapsedMillis())
        assertEquals(25_000L, timer.close())
        elapsed += 5_000
        assertEquals(25_000L, timer.elapsedMillis())
    }

    @Test
    fun okSpinUsesConfiguredDurationAndDayLimit() {
        assertEquals(OkSpinOutcome.INSUFFICIENT_PLAY_TIME, okSpinOutcome(true, 29_999, 30_000, 0, 5))
        assertEquals(OkSpinOutcome.QUALIFIED, okSpinOutcome(true, 30_000, 30_000, 4, 5))
        assertEquals(OkSpinOutcome.DAILY_LIMIT, okSpinOutcome(true, 52_000, 30_000, 5, 5))
        assertEquals(OkSpinOutcome.INSUFFICIENT_PLAY_TIME, okSpinOutcome(true, 41_000, 42_000, 0, 2))
        assertEquals(OkSpinOutcome.LAUNCH_FAIL, okSpinOutcome(false, 0, 30_000, 0, 5))
    }

    @Test
    fun shortSessionsWithNoQuotaHaveTheirOwnSilentOutcome() {
        assertEquals(OkSpinOutcome.LAUNCH_FAIL, okSpinOutcome(false, 0, 30_000, 5, 5))
        assertEquals(OkSpinOutcome.INSUFFICIENT_PLAY_TIME, okSpinOutcome(true, 29_999, 30_000, 4, 5))
        for (elapsed in listOf(0L, 29_999L)) {
            val outcome = okSpinOutcome(true, elapsed, 30_000, 5, 5)
            assertEquals(OkSpinOutcome.INSUFFICIENT_PLAY_TIME_NO_QUOTA, outcome)
            assertEquals("insufficient_play_time", outcome.analyticsValue)
        }
        assertEquals(OkSpinOutcome.DAILY_LIMIT, okSpinOutcome(true, 30_000, 30_000, 5, 5))
    }

    @Test
    fun loadCallbackAfterReturnCannotMakeTheSessionEligible() {
        var elapsed = 1_000L
        val timer = OkSpinTimer { elapsed }
        timer.setVisible(true)
        timer.close()
        timer.onListOpened()
        elapsed += 40_000L

        assertFalse(timer.everLoaded)
        assertEquals(0L, timer.elapsedMillis())
    }

    @Test
    fun localDayChangesAtMidnightInEachBusinessZone() {
        val now = Instant.parse("2026-12-06T04:59:59Z").toEpochMilli()
        val ny = ZoneId.of("America/New_York")
        assertEquals(LocalDate.of(2026, 12, 5).toEpochDay(), rewardBusinessDay(now, ny))
        assertEquals(LocalDate.of(2026, 12, 6).toEpochDay(), rewardBusinessDay(now + 1_000L, ny))
    }
}
