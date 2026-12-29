package com.kineticafeel.shortdrama.config

import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class UnitedStatesMarketTest {
    private val asset: String get() = listOf(File("src/main/assets/reward/withdraw_config.json"),
        File("app/src/main/assets/reward/withdraw_config.json")).first { it.exists() }.readText()

    @Test
    fun onlyEnglishBrazilAndIndonesiaEnableSpecialWithdraw() {
        val enabled = setOf(AppLanguage.ENGLISH, AppLanguage.PORTUGUESE_BR, AppLanguage.INDONESIAN)
        AppLanguage.entries.forEach { language ->
            assertEquals(language.tag, language in enabled, SpecialWithdrawGate.isEnabled(language))
            if (language !in enabled) {
                assertEquals(AppMarket.DEFAULT, AppMarket.fromLanguage(language))
                val tier = WithdrawConfigLoader.parseOrNull(asset, language)!!.tiers.first()
                assertEquals(0.1, tier.amount, 0.0)
                assertEquals(8, tier.threshold.watch)
            }
        }
        assertEquals(AppMarket.UNITED_STATES, AppMarket.fromLanguage(AppLanguage.ENGLISH))
    }

    @Test
    fun usSpecialTiersUseOneAndThreeForDisplayBalanceAndFunding() {
        val us = WithdrawConfigLoader.parseOrNull(asset, AppLanguage.ENGLISH)!!.tiers.filter { it.isSpecial }
        assertTrue(SpecialWithdrawGate.isEnabled(AppLanguage.ENGLISH))
        assertEquals(listOf(1.0, 3.0), us.map { it.amount })
        assertEquals(listOf(1.0, 3.0), us.map { it.prices!!.forMarket(AppMarket.UNITED_STATES) })
        assertEquals(listOf(18, 38), us.map { it.threshold.watch })
        assertEquals(listOf(20, 40), us.map { it.threshold.effectiveWatch(1) })
        assertEquals(listOf(22, 42), us.map { it.threshold.effectiveWatch(2) })
        assertEquals(listOf(24, 44), us.map { it.threshold.effectiveWatch(3) })
        assertTrue(us[1].lotteryGated)
        assertEquals(listOf(0, 1), us.map { it.payout!!.serviceTierIndex })
        listOf(AppLanguage.PORTUGUESE_BR, AppLanguage.INDONESIAN).forEach { language ->
            val tiers = WithdrawConfigLoader.parseOrNull(asset, language)!!.tiers.filter { it.isSpecial }
            assertEquals(listOf(0.1, 0.3), tiers.map { it.amount })
        }
    }

    @Test
    fun oldRemoteReceivesUsSettlementDefaultsAndExplicitOverrideWins() {
        val old = """{"tiers":[{"id":"tier_01","amount":{"us":0.1,"br":0.5},"threshold":{"watch":8},"payout":{}}]}"""
        val merged = WithdrawConfigLoader.parseOrNull(old, AppLanguage.ENGLISH, asset)!!.tiers.single()
        assertEquals(18, merged.threshold.watch)
        assertEquals(20, merged.threshold.effectiveWatch(1))
        assertEquals(1.0, merged.amount, 0.0)
        assertEquals(1.0, merged.prices!!.us, 0.0)
        val override = old.replace("\"payout\":{}", "\"baseAmountOverrideByRegion\":{\"us\":2},\"payout\":{}")
        assertEquals(2.0, WithdrawConfigLoader.parseOrNull(override, AppLanguage.ENGLISH, asset)!!.tiers.single().amount, 0.0)
    }
}
