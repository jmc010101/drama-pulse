package com.kineticafeel.shortdrama.config

import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class IndonesiaMarketTest {
    private fun asset(): String = listOf(File("src/main/assets/reward/withdraw_config.json"),
        File("app/src/main/assets/reward/withdraw_config.json")).first { it.exists() }.readText()

    @Test
    fun specialMarketsShareGateButHaveOwnAmountsAndThresholds() {
        assertTrue(SpecialWithdrawGate.isEnabled(AppLanguage.INDONESIAN))
        assertTrue(SpecialWithdrawGate.isEnabled(AppLanguage.PORTUGUESE_BR))
        assertTrue(SpecialWithdrawGate.isEnabled(AppLanguage.ENGLISH))
        val id = requireNotNull(WithdrawConfigLoader.parseOrNull(asset(), AppLanguage.INDONESIAN))
        val br = requireNotNull(WithdrawConfigLoader.parseOrNull(asset(), AppLanguage.PORTUGUESE_BR))
        assertEquals(listOf(18, 38), id.tiers.filter { it.isSpecial }.map { it.threshold.watch })
        assertEquals(listOf(8, 18), br.tiers.filter { it.isSpecial }.map { it.threshold.watch })
        assertEquals(listOf(1000.0, 3000.0), id.tiers.filter { it.isSpecial }.map { it.prices?.forMarket(AppMarket.INDONESIA) })
        assertTrue(CheckInDayConfig(day = 2, type = CheckInType.CASH, amount = 10.0,
            brType = CheckInType.UNLOCK).resolvedType(AppMarket.INDONESIA.supportsSpecialWithdraw) == CheckInType.UNLOCK)
    }

    @Test
    fun olderRemoteConfigKeepsBundledIndonesiaFields() {
        val remote = """{"tiers":[{"id":"tier_01","amount":{"us":0.1,"br":0.5},"threshold":{"watch":8},"payout":{}}]}"""
        val config = requireNotNull(WithdrawConfigLoader.parseOrNull(remote, AppLanguage.INDONESIAN, asset()))
        assertEquals(18, config.tiers.single().threshold.watch)
        assertEquals(1000.0, config.tiers.single().prices?.forMarket(AppMarket.INDONESIA))
    }

    @Test
    fun explicitRemoteIndonesiaConfigurationOverridesBundledDefaults() {
        val remote = """{"tiers":[{"id":"tier_01","amount":{"us":0.1,"br":0.5,"id":1500},"threshold":{"watch":8},"thresholdByRegion":{"id":{"watch":25}},"payout":{}}]}"""
        val config = requireNotNull(WithdrawConfigLoader.parseOrNull(remote, AppLanguage.INDONESIAN, asset()))
        assertEquals(25, config.tiers.single().threshold.watch)
        assertEquals(1500.0, config.tiers.single().prices?.forMarket(AppMarket.INDONESIA))
    }

    @Test
    fun indonesianProofsUseWalletExamplesAndRupiahWithoutBrazilOrUsFallback() {
        val file = listOf(File("src/main/assets/reward/withdraw_proofs_config.json"),
            File("app/src/main/assets/reward/withdraw_proofs_config.json")).first { it.exists() }
        val config = WithdrawProofsConfigLoader.parse(JSONObject(file.readText()), AppLanguage.INDONESIAN)
        assertEquals(30, config.proofs.size)
        assertTrue(config.proofs.all { it.method == "DANA" && it.country == "ID" })
        assertEquals(1000.0, config.proofs.first().amount, 0.0)
        assertTrue(config.proofs.all { it.rating == 0 && it.amountText.startsWith("Rp") })
        assertEquals("Contoh transfer", config.labels.status)
        assertEquals("Penerima", config.labels.recipient)
    }
}
