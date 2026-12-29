package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.WithdrawThreshold
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.data.CurrencyController
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecord
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.ui.components.formatCashBalance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WithdrawAmountFormattingTest {

    private val brlCurrency = CurrencyController(
        initialLanguage = AppLanguage.PORTUGUESE_BR,
    )

    @Test
    fun cashBalanceTruncatesSubCentRemainders() {
        val market = AppMarket.UNITED_STATES

        assertEquals("$3.16", formatCashBalance(3_166_223L, market))
        assertEquals("$3.17", formatCashBalance(3_170_000L, market))
        assertEquals("$0.00", formatCashBalance(9_999L, market))
    }

    @Test
    fun cashBalanceConvertsMicrosBeforeApplyingMarketPrecision() {
        val brazil = AppMarket.BRAZIL.copy(fallbackUsdRate = 5.16, currencyDecimals = 2)
        val indonesia = AppMarket.INDONESIA.copy(fallbackUsdRate = 16_000.0, currencyDecimals = 0)

        assertTrue(formatCashBalance(3_166_223L, brazil).contains("16,33"))
        assertTrue(formatCashBalance(3_166_223L, indonesia).contains("50.659"))
    }

    @Test
    fun recordWithTierIdUsesSameFixedRegionalPriceAsTier() {
        val tier = tier(id = "tier_01", amount = 0.1, br = 0.5)
        val formatted = brlCurrency.formatWithdrawalRecordAmount(record(0.1, tier.id), listOf(tier))

        assertTrue(formatted.contains("R$") && formatted.contains("0,50"))
        assertFalse("不应把基准金额按实时汇率换算成 0,55：$formatted", formatted.contains("0,55"))
    }

    @Test
    fun legacyRecordUsesFixedPriceWhenAmountUniquelyMatchesTier() {
        val tier = tier(id = "tier_02", amount = 0.3, br = 1.5)
        val formatted = brlCurrency.formatWithdrawalRecordAmount(record(0.3, tierId = null), listOf(tier))

        assertTrue(formatted.contains("R$") && formatted.contains("1,50"))
    }

    @Test
    fun unknownTierFallsBackToNormalRecordFormatting() {
        val currentTierWithSameAmount = tier(id = "tier_current", amount = 0.1, br = 0.5)
        val formatted = brlCurrency.formatWithdrawalRecordAmount(
            record(0.1, "tier_removed"),
            listOf(currentTierWithSameAmount),
        )

        assertEquals("$0.10", formatted)
    }

    @Test
    fun originalIndonesiaAmountSurvivesLanguageAndTierChanges() {
        val snapshot = record(0.1, "removed").copy(
            method = "DANA", originalCurrencyCode = "IDR", originalAmount = 1500.0,
        )
        val before = brlCurrency.formatWithdrawalRecordAmount(snapshot, emptyList())
        assertTrue(before.contains("Rp") && before.contains("1.500"))
        brlCurrency.updateLanguage(AppLanguage.ENGLISH)
        assertEquals(before, brlCurrency.formatWithdrawalRecordAmount(snapshot, listOf(tier("removed", 50.0, 99.0))))
    }

    @Test
    fun legacyIndonesiaRecordUsesWalletCurrencyEvenInPortuguese() {
        val tier = tier("tier_01", 0.1, 0.5).copy(prices = RegionPrices(0.1, 0.5, mapOf("id" to 1500.0)))
        for (method in listOf("DANA", "OVO", "ShopeePay")) {
            val formatted = brlCurrency.formatWithdrawalRecordAmount(record(0.1, tier.id).copy(method = method), listOf(tier))
            assertTrue(formatted.contains("Rp") && formatted.contains("1.500"))
        }
    }

    @Test
    fun compactTierUsesFixedLocalPriceWithoutConvertingItAgain() {
        val currency = CurrencyController(AppLanguage.INDONESIAN)
        val prices = RegionPrices(100.0, 500.0, mapOf("id" to 1_755_668.0))
        assertEquals("Rp1,8M", currency.formatAbbreviatedTierAmount(prices, 100.0))
        assertTrue(currency.formatTierAmount(prices, 100.0).contains("1.755.668"))
    }

    @Test
    fun compactTierConvertsBaseWhenNoRegionalPriceExists() {
        val currency = CurrencyController(
            AppLanguage.INDONESIAN,
        )
        assertEquals("Rp4,8M", currency.formatAbbreviatedTierAmount(null, 300.0))
    }

    @Test
    fun smallFixedTierKeepsItsExactAmount() {
        val prices = RegionPrices(us = 0.1, br = 0.5)
        assertEquals(brlCurrency.formatTierAmount(prices, 0.1), brlCurrency.formatAbbreviatedTierAmount(prices, 0.1))
    }

    private fun tier(id: String, amount: Double, br: Double) = WithdrawTier(
        id = id,
        amount = amount,
        threshold = WithdrawThreshold(watch = 0),
        limit = 0,
        prices = RegionPrices(us = amount, br = br),
    )

    private fun record(amount: Double, tierId: String?) = WithdrawalRecord(
        id = 1L,
        amount = amount,
        method = "PIX",
        account = "account",
        serverRecordNo = null,
        status = WithdrawalStatus.PENDING,
        createdAtMillis = 0L,
        tierId = tierId,
    )
}
