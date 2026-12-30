package com.kineticafeel.shortdrama.ad

import com.kineticafeel.shortdrama.data.economy.AdRevenueStore
import com.kineticafeel.shortdrama.data.economy.FakeEconomyDao
import com.kineticafeel.shortdrama.settleAdRevenue
import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import com.kineticafeel.shortdrama.ui.screens.withdraw.PayoutEventReporter
import com.kineticafeel.shortdrama.ui.screens.withdraw.PayoutEventType
import com.remax.ads.AdFormat
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** 从 SDK 事件一直校验到出款队列和账本，避免竞价单位或入口形态影响真实收益。 */
class RemaxHostRevenueTest {
    @Test
    fun mixedWinnerSettlesInMainUnitsAndDoesNotRepeatForLateRevenue() = runTest {
        val payouts = mutableListOf<Pair<Double, String?>>()
        val reporter = PayoutEventReporter { type, amount, format, market ->
            assertEquals(null, market)
            assertEquals(PayoutEventType.AD_COMPLETE, type)
            payouts.add(amount to format)
        }
        val ledger = AdRevenueStore(FakeEconomyDao())
        val sink = RemaxAdEvents(
            targets = RemaxAdTargets(FakeSharedPreferences(), { null }, {}),
            report = { _, _ -> },
            reportByName = { _, _, _ -> },
            reportRevenue = {},
            history = AdInteractions(),
            onAdRevenue = { data ->
                settleAdRevenue(data, reporter::reportAdComplete) { amount ->
                    launch { ledger.add(amount) }
                }
            },
        )
        val fields = mapOf(
            "position" to AdPositions.APP_OPEN, "session_id" to "mixed", "ad_format" to "Interstitial",
            "ad_platform" to "Admob", "ad_unit_name" to "test", "value" to 0.000123, "currency" to "USD",
        )
        trackAdRequest(AdPositions.APP_OPEN, AdFormat.OPEN) { sink.record("ad_position", fields) }
        repeat(2) { sink.record("ad_impression", fields) }
        sink.record("ad_revenue_adjusted", fields + ("value" to 0.01))
        sink.record("ad_impression", fields + mapOf("session_id" to "zero", "value" to 0.0))
        sink.record("ad_impression", fields + mapOf("session_id" to "other", "currency" to "EUR"))
        testScheduler.runCurrent()
        assertEquals(listOf(0.000123 to "Interstitial", 0.0 to "Interstitial"), payouts)
        // 延续旧账本的正值累加规则，非美元不向出款接口上报。
        assertEquals(0.000246, ledger.currentAmount(), 1e-10)
    }
}
