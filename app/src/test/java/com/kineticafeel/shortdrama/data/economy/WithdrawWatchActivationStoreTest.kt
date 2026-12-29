package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class WithdrawWatchActivationStoreTest {
    private val zone = ZoneOffset.UTC

    @Test
    fun explicitActivationStartsAtDayOneAndPersistsAcrossInstances() {
        val prefs = FakeSharedPreferences()
        val first = WithdrawWatchActivationStore(prefs)

        assertEquals(null, first.activationDay("tier_04", millis(2), zone))
        first.activate("tier_04", millis(2), zone)
        assertEquals(1, first.activationDay("tier_04", millis(2), zone))
        assertEquals(2, first.activationDay("tier_04", millis(3), zone))

        val restarted = WithdrawWatchActivationStore(prefs)
        assertEquals(7, restarted.activationDay("tier_04", millis(8), zone))
        assertEquals(9, restarted.activationDay("tier_04", millis(10), zone))
    }

    @Test
    fun repeatedActivationIsIdempotentAndDoesNotRestartCycle() {
        val prefs = FakeSharedPreferences()
        val store = WithdrawWatchActivationStore(prefs)

        store.activate("tier_04", millis(2), zone)
        assertEquals(3, store.activationDay("tier_04", millis(4), zone))
        store.activate("tier_04", millis(6), zone)
        assertEquals(6, store.activationDay("tier_04", millis(7), zone))
    }

    private fun millis(dayOfMonth: Int): Long =
        LocalDate.of(2026, 8, dayOfMonth).atStartOfDay(zone).toInstant().toEpochMilli()
}
