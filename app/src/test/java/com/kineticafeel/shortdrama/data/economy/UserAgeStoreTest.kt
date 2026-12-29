package com.kineticafeel.shortdrama.data.economy

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgeStoreTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")

    @Test
    fun firstLocalCalendarDayIsDayOneAndMidnightStartsNextDay() {
        val firstOpened = Instant.parse("2026-08-03T15:59:00Z").toEpochMilli() // 上海 23:59

        assertEquals(
            1,
            resolveUserAgeDay(firstOpened, Instant.parse("2026-08-03T15:59:59Z").toEpochMilli(), shanghai),
        )
        assertEquals(
            2,
            resolveUserAgeDay(firstOpened, Instant.parse("2026-08-03T16:00:00Z").toEpochMilli(), shanghai),
        )
    }

    @Test
    fun clockRollbackNeverProducesDayZeroOrNegative() {
        val firstOpened = Instant.parse("2026-08-03T00:00:00Z").toEpochMilli()
        val rolledBack = Instant.parse("2026-08-01T00:00:00Z").toEpochMilli()

        assertEquals(1, resolveUserAgeDay(firstOpened, rolledBack, ZoneId.of("UTC")))
    }
}
