package com.kineticafeel.shortdrama.data.economy

import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CashPoolProgressTest {
    @Test
    fun periodUsesLocalMidnightAcrossDaylightSaving() {
        val zone = ZoneId.of("America/New_York")
        val schedule = LocalDate.of(2026, 3, 7)
        val lastDay = schedule.plusDays(6)
        val window = cashPoolWindow(lastDay, schedule, 7, zone)!!
        assertEquals(schedule, window.startsOn)
        assertEquals(schedule.plusDays(7), window.endsOn)
        assertEquals(167 * 3_600_000L, window.endsAtMillis - window.startsAtMillis)
        assertEquals(window.endsAtMillis, cashPoolWindow(window.endsOn, schedule, 7, zone)!!.startsAtMillis)
        assertNull(cashPoolWindow(schedule.minusDays(1), schedule, 7, zone))
    }

    @Test
    fun prizeCountsEachSimulatedParticipantAsOne() {
        assertEquals(BigDecimal("156.52"), cashPoolPrize(
            pool = BigDecimal("1200"), userWeight = BigDecimal("1.5"), simulatedParticipants = 10,
            currencyDecimals = 2,
        ))
        assertEquals(BigDecimal.ZERO, cashPoolPrize(
            pool = BigDecimal("1200"), userWeight = BigDecimal.ZERO, simulatedParticipants = 10,
            currencyDecimals = 2,
        ))
    }
}
