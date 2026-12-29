package com.kineticafeel.shortdrama.ui.screens.tasks

import com.kineticafeel.shortdrama.config.CoinEconomyConfigResolver
import com.kineticafeel.shortdrama.data.economy.CashPoolStatus
import com.kineticafeel.shortdrama.data.economy.ExchangeSpinOpportunity
import java.io.File
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletActivityTasksTest {
    private val rules = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
        .map { File(it, "app/src/main/assets/reward") }
        .first { it.isDirectory }
    private val config = CoinEconomyConfigResolver(
        File(rules, "coin_economy_config.json").readText(),
        File(rules, "reward_config.json").readText(),
    ).resolve(remote = mapOf(
        "interactive_ad_url_us" to "https://okspin.example/us",
        "interactive_ad_url_br" to "",
        "interactive_ad_reward_coins" to "2350",
    )).config
    private val period = CashPoolStatus("us:period", 12345678, BigDecimal("4250"), 120, 2, 5, false, BigDecimal.ZERO,
        BigDecimal.ZERO, null, emptyList())

    @Test
    fun unqualifiedCashPoolEntryShowsTheSharePerParticipant() {
        val preview = period.copy(poolAmount = BigDecimal("5000"), participants = 109)
        assertEquals(BigDecimal("45.87"), preview.entryPrize(currencyDecimals = 2))
        assertEquals(BigDecimal("45.87"), preview.copy(qualifiedEpisodes = 5).entryPrize(currencyDecimals = 2))
        assertEquals(BigDecimal("45"), preview.entryPrize(currencyDecimals = 0))
    }

    @Test
    fun joinedCashPoolEntryShowsThePersonalEstimateOrSettledPrize() {
        val joined = period.copy(qualifiedEpisodes = period.qualifyingEpisodes, joined = true, expectedPrize = BigDecimal("62.40"))
        assertEquals(BigDecimal("62.40"), joined.entryPrize(currencyDecimals = 2))
        assertEquals(BigDecimal("58.75"), joined.copy(finalPrize = BigDecimal("58.75")).entryPrize(currencyDecimals = 2))
    }

    @Test
    fun gatesEachActivityByItsSwitchAndCurrentMarketEvenWithOldProgress() {
        val enabled = walletActivityTasks(config, "us", 11, listOf(opportunity("us", 11)), period)
        assertSame(period, enabled.pool)
        assertEquals(1, enabled.spin?.available)
        assertTrue(enabled.showInteractiveAd)

        val unsupported = walletActivityTasks(config, "mx", 11, listOf(opportunity("mx", 11)), period)
        assertNull(unsupported.pool)
        assertNull(unsupported.spin)
        assertFalse(unsupported.showInteractiveAd)

        val withoutPool = config.copy(cashPool = config.cashPool.copy(enabled = false))
        assertNull(walletActivityTasks(withoutPool, "us", 11, emptyList(), period).pool)
        val withoutSpin = config.copy(spin = config.spin.copy(enabled = false))
        assertNull(walletActivityTasks(withoutSpin, "us", 11, emptyList(), period).spin)
        val withoutPlay = config.copy(interactiveAd = config.interactiveAd.copy(enabled = false))
        assertFalse(walletActivityTasks(withoutPlay, "us", 11, emptyList(), period).showInteractiveAd)
        assertFalse(walletActivityTasks(config, "br", 11, emptyList(), period).showInteractiveAd)
    }

    @Test
    fun usesOnlyUnusedSpinOpportunitiesFromTheCurrentDayAndMarket() {
        val opportunities = listOf(opportunity("us", 9), opportunity("us", 10, used = true),
            opportunity("br", 10), opportunity("us", 10))
        val entries = walletActivityTasks(config, "us", 10, opportunities, null)

        assertNull(entries.pool)
        assertEquals(1, entries.spin?.available)
        assertEquals(3, entries.spin?.limit)
        assertEquals(0, walletActivityTasks(config, "us", 11, opportunities, null).spin?.available)
    }

    private fun opportunity(market: String, day: Long, used: Boolean = false) =
        ExchangeSpinOpportunity("$market:$day:$used", day, market, "USD", "1", day, used)
}
