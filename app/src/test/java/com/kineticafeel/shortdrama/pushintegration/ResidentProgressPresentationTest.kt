package com.kineticafeel.shortdrama.pushintegration

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import com.kineticafeel.shortdrama.config.WithdrawThreshold
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.data.CurrencyController
import com.kineticafeel.shortdrama.data.CurrencyFormatter
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.ui.components.priceText
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class ResidentProgressPresentationTest {
    @Test fun notificationAndHomeUseSameFixedSpecialTierAmountAsWithdrawalAndPlayer() {
        val currency = CurrencyController(AppLanguage.PORTUGUESE_BR)
        for ((base, fixed) in listOf(0.1 to 0.5, 0.3 to 1.5)) {
            val tier = WithdrawTier(amount = base, threshold = WithdrawThreshold(watch = 3),
                limit = 0, prices = RegionPrices(base, fixed))
            val expected = currency.formatRegionalAmount(tier.prices, tier.amount)
            assertTrue(expected.contains(if (base == 0.1) "0,50" else "1,50"))
            assertEquals(expected, tier.priceText(currency))
            assertEquals(expected, currency.formatTierAmount(tier))
            val notification = residentPendingProgressMessage(
                SpecialWithdrawTierResolution.Pending(tier, 3), CurrencyFormatter(AppMarket.BRAZIL),
            ) { count, amount -> "Faltam $count episódios para sacar $amount" }
            assertEquals("Faltam 3 episódios para sacar $expected", notification.text)
            assertEquals(setOf("3", expected), notification.spanStyles.map {
                notification.text.substring(it.start, it.end)
            }.toSet())
        }
    }

    @Test fun progressUsesActualEpisodeOrBalanceTarget() {
        assertEquals(0, residentProgressFraction(0.0, 300.0))
        assertEquals(750, residentProgressFraction(15.0, 20.0))
        assertEquals(933, residentProgressFraction(280.0, 300.0))
        assertEquals(1000, residentProgressFraction(320.0, 300.0))
        assertEquals(0, residentProgressFraction(-1.0, 20.0))
        assertEquals(0, residentProgressFraction(5.0, 0.0))
        assertEquals(0, residentProgressFraction(Double.NaN, 20.0))
    }
}
