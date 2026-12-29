package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.i18n.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WithdrawTierViewEventTest {
    @Test
    fun exposureUsesCurrencyStringsForTiersAndNumericBalances() {
        val values = WithdrawTierViewEvent(listOf("R$ 0,10", "R$ 0,50", "R$ 1,50"), 64.25, 0.056789, 2).values()
        assertEquals(setOf("visible_amount", "balance", "ad_revenue_balance", "today_used_count"), values.keys)
        assertEquals(listOf("R$ 0,10", "R$ 0,50", "R$ 1,50"), values["visible_amount"])
        assertTrue((values["visible_amount"] as List<*>).all { it is String })
        assertEquals(64.25, values["balance"])
        assertEquals(0.056789, values["ad_revenue_balance"])
        assertEquals(2, values["today_used_count"])
        val regional = regionalAnalyticsValues("withdraw_tier_view", values, AppLanguage.PORTUGUESE_BR)
        assertEquals("BRL", regional["amount_currency"])
        assertEquals("USD", regional["ad_revenue_currency"])
        assertEquals("br", regional["app_market"])
        assertEquals(values["visible_amount"], regional["visible_amount"])
        assertEquals(64.25, regional["balance"])
    }
}
