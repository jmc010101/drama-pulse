package com.kineticafeel.shortdrama.ad

import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RemaxFrequencyMigrationTest {
    private val today = LocalDate.of(2026, 1, 1)
    private val target = FakeSharedPreferences()

    @Test
    fun keepsNativeAndFullscreenCountsWithoutDoubleCountingTheTotal() {
        val stores = mapOf(
            "ad_config_Total_Native" to record(5, 1),
            "ad_config_Total_FullNative" to record(2, 2),
            "ad_config_Admob_Native" to record(4, 1, 100),
            "ad_config_Admob_FullNative" to record(2, 2, 200),
            "ad_config_TopOn_Splash" to record(3, 1),
        )
        migrateAdFrequency(target, today) { stores[it].orEmpty() }
        assertEquals(today.toString(), target.getString("day", null))
        assertEquals(7, target.getInt("Native.$today.shows", 0))
        assertEquals(3, target.getInt("Native.$today.clicks", 0))
        assertEquals(6, target.getInt("Native.Admob.$today.shows", 0))
        assertEquals(3, target.getInt("Native.Admob.$today.clicks", 0))
        assertEquals(200L, target.getLong("Native.Admob.last", 0L))
        assertEquals(3, target.getInt("Splash.TopOn.$today.shows", 0))
        migrateAdFrequency(target, today.plusDays(1)) { error("already imported") }
    }

    @Test
    fun preservesCrossMidnightCooldownButDropsYesterdayAndInvalidDailyUsage() {
        migrateAdFrequency(target, today) {
            when (it) {
                "ad_config_GAM_Rewarded" -> record(4, 1, 999, today.minusDays(1))
                "ad_config_Pangle_Interstitial" -> record(-2, -4)
                "ad_config_Total_Native", "ad_config_Total_FullNative" -> record(Int.MAX_VALUE, Int.MAX_VALUE)
                else -> emptyMap<String, Any>()
            }
        }
        assertEquals(999L, target.getLong("Rewarded.GAM.last", 0L))
        assertFalse(target.contains("Rewarded.GAM.$today.shows"))
        assertFalse(target.contains("Rewarded.GAM.$today.clicks"))
        assertFalse(target.contains("Interstitial.Pangle.$today.shows"))
        assertEquals(Int.MAX_VALUE, target.getInt("Native.$today.shows", 0))
        assertEquals(Int.MAX_VALUE, target.getInt("Native.$today.clicks", 0))
    }

    private fun record(shows: Int, clicks: Int, last: Long = 0, day: LocalDate = today) = mapOf(
        "last_date" to day.toString(),
        "daily_show_count" to shows,
        "daily_click_count" to clicks,
        "last_show_time" to last,
    )
}
