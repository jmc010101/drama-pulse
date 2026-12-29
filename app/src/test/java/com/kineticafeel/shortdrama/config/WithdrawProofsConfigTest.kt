package com.kineticafeel.shortdrama.config

import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WithdrawProofsConfigTest {
    private fun asset(name: String): String = listOf(
        File("src/main/assets/reward/$name.json"),
        File("app/src/main/assets/reward/$name.json"),
    ).first { it.exists() }.readText()

    private val root = JSONObject(asset("withdraw_proofs_config"))
    private val markets = WithdrawalMarketConfig.parse(asset("withdrawal_market_config"))

    private fun parse(market: AppMarket) =
        WithdrawProofsConfigLoader.parse(root, AppLanguage.ENGLISH, market)

    private fun ids(region: String): List<String> = root.getJSONArray(region).let { rows ->
        (0 until rows.length()).map { rows.getJSONObject(it).getString("txnId") }
    }

    @Test
    fun realPayoutCountriesKeepOnlyTheirOwnProofsInConfiguredOrder() {
        for (country in listOf("us", "br", "id")) {
            val proofs = parse(markets.countries.getValue(country)).proofs
            assertEquals(ids(country.uppercase()), proofs.map { it.txnId })
            assertTrue(proofs.all { it.country.equals(country, ignoreCase = true) })
        }
    }

    @Test
    fun allOrdinaryMarketsShareTheSameProofsWithOnlyTheirCountryPromoted() {
        val rows = root.getJSONArray("GLOBAL")
        val source = (0 until rows.length()).map { rows.getJSONObject(it) }
        for (market in markets.countries.values.filterNot { it.supportsSpecialWithdraw }) {
            val own = source.filter { it.getString("country").equals(market.key, true) }
            val others = source.filterNot { it.getString("country").equals(market.key, true) }
            val actual = parse(market).proofs
            assertEquals(market.key, (own + others).map { it.getString("txnId") }, actual.map { it.txnId })
            assertEquals(market.key, (own + others).map { it.getString("amountText") }, actual.map { it.amountText })
        }
    }

    @Test
    fun missingCountriesAndDefaultDoNotPromoteSameCurrencyOrUsProofs() {
        for (market in listOf(markets.defaultMarket) + listOf("ec", "nl", "gb").map(markets.countries::getValue)) {
            assertEquals(market.key, ids("GLOBAL"), parse(market).proofs.map { it.txnId })
        }
    }

    @Test
    fun sharedReceiptLabelsFollowUiLanguageWithoutChangingCountrySelection() {
        val config = WithdrawProofsConfigLoader.parse(root, AppLanguage.INDONESIAN, markets.countries.getValue("jp"))
        assertEquals("JP", config.proofs.first().country)
        assertEquals("Pembayaran terkirim", config.labels.status)
        assertEquals("¥ 100", config.proofs.first().amountText)
        assertEquals("$ 1.00", config.proofs.first { it.country == "US" }.amountText)
    }

    @Test
    fun absentProofGroupIsEmptyInsteadOfUsingAnotherRealPayoutCountry() {
        val missing = JSONObject("""{"US":[{"name":"US only"}]}""")
        for (market in listOf(markets.defaultMarket, markets.countries.getValue("id"), markets.countries.getValue("jp"))) {
            assertTrue(WithdrawProofsConfigLoader.parse(missing, AppLanguage.ENGLISH, market).proofs.isEmpty())
        }
    }
}
