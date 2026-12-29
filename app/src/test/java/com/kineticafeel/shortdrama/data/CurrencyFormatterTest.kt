package com.kineticafeel.shortdrama.data

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.WithdrawConfigLoader
import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*

class CurrencyFormatterTest {
    private fun asset(name: String) = listOf(File("src/main/assets/reward/$name"),
        File("app/src/main/assets/reward/$name")).first { it.isFile }.readText()

    @Before fun loadMarkets() { AppMarket.install(asset("withdrawal_market_config.json")) }
    @After fun resetMarkets() { AppMarket.install(null) }

    @Test fun everyMarketUsesLocalRateInBothUiAndBackground() {
        AppMarket.entries.forEach { market ->
            val ui = CurrencyController(AppLanguage.ENGLISH, marketProvider = { market })
            val background = CurrencyFormatter(market)
            assertEquals(market.key, market.fallbackUsdRate, ui.usdRate, 0.0)
            for (base in listOf(0.1, 1.0, 100.0, 300.0)) {
                assertEquals(market.key, ui.format(base), background.format(base))
                assertEquals(market.key, ui.formatCompact(base), background.formatCompact(base))
                assertEquals(market.key, ui.formatAbbreviated(base), background.formatAbbreviated(base))
            }
        }
    }

    @Test fun brazilRateMatchesAllOrdinaryFixedTiersButPreservesSpecialPrices() {
        val market = AppMarket.BRAZIL
        val formatter = CurrencyFormatter(market)
        val tiers = WithdrawConfigLoader.parseOrNull(asset("withdraw_config.json"),
            AppLanguage.PORTUGUESE_BR, market = market)!!.tiers
        assertEquals(5.16, formatter.usdRate, 0.0)
        tiers.filterNot { it.isSpecial }.forEach { tier ->
            assertEquals(tier.id, tier.prices!!.br, tier.amount * formatter.usdRate, 0.000001)
            assertEquals(tier.id, formatter.formatCompact(tier.amount), formatter.formatTierAmount(tier))
        }
        val special = tiers.first { it.id == "tier_01" }
        assertTrue(formatter.formatTierAmount(special).contains("0,50"))
        assertTrue(formatter.formatCompact(special.amount).contains("0,52"))
    }

    @Test fun missingFixedPriceUsesLocalRateAndConfiguredPriceIsNotConvertedTwice() {
        val market = AppMarket.INDONESIA
        val formatter = CurrencyFormatter(market)
        val tiers = WithdrawConfigLoader.parseOrNull(asset("withdraw_config.json"),
            AppLanguage.INDONESIAN, market = market)!!.tiers
        assertTrue(formatter.formatTierAmount(tiers.first { it.id == "tier_01" }).contains("1.000"))
        val ordinary = tiers.first { it.id == "tier_03" }
        assertEquals(formatter.formatCompact(100.0), formatter.formatTierAmount(ordinary))
        assertEquals(formatter.formatCompact(100.0), formatter.formatTierAmount(ordinary.copy(prices = null)))
    }

    @Test fun exposureTierUsesFixedRegionalPriceInsteadOfConvertingBaseTwice() {
        val cases = listOf(
            Triple(AppMarket.BRAZIL, AppLanguage.PORTUGUESE_BR, 0.5),
            Triple(AppMarket.INDONESIA, AppLanguage.INDONESIAN, 1000.0),
            Triple(AppMarket.UNITED_STATES, AppLanguage.ENGLISH, 1.0),
        )
        cases.forEach { (market, language, expected) ->
            val tier = WithdrawConfigLoader.parseOrNull(asset("withdraw_config.json"), language,
                market = market)!!.tiers.first { it.id == "tier_01" }
            assertEquals(market.key, CurrencyFormatter(market).formatFixed(expected), CurrencyFormatter(market).formatTierAmount(tier))
        }
    }
}
