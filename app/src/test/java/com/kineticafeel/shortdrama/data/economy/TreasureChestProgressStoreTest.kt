package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class TreasureChestProgressStoreTest {
    private val store = TreasureChestProgressStore(FakeSharedPreferences())
    private val utc = ZoneId.of("UTC")

    @Test
    fun countdownBecomesReadyAndConsumeRestartsIt() {
        val initial = store.snapshot(20, 60_000L, nowMillis = 1_000L, zoneId = utc)
        assertFalse(initial.isReady)
        assertEquals(20, initial.remainingDraws)

        val ready = store.snapshot(20, 60_000L, nowMillis = 61_000L, zoneId = utc)
        assertTrue(ready.isReady)

        val consumed = store.consumeDraw(20, 60_000L, nowMillis = 61_000L, zoneId = utc)
        assertEquals(19, consumed.remainingDraws)
        assertFalse(consumed.isReady)
        assertEquals(60, consumed.remainingSeconds)
    }

    @Test
    fun newLocalDayResetsDailyDraws() {
        store.snapshot(2, 0L, nowMillis = 1_000L, zoneId = utc)
        store.consumeDraw(2, 0L, nowMillis = 2_000L, zoneId = utc)
        assertEquals(1, store.snapshot(2, 0L, nowMillis = 3_000L, zoneId = utc).remainingDraws)

        val nextDay = store.snapshot(2, 0L, nowMillis = 86_401_000L, zoneId = utc)
        assertEquals(2, nextDay.remainingDraws)
        assertTrue(nextDay.isReady)
    }
}
