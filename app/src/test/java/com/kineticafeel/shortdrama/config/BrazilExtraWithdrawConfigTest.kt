package com.kineticafeel.shortdrama.config

import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BrazilExtraWithdrawConfigTest {
    private fun asset(path: String): String = listOf(File(path), File("app/$path"))
        .first(File::isFile).readText()

    private val prodJson get() = asset("src/main/assets/reward/withdraw_config.json")
    private val onlineJson: String
        get() = JSONObject(prodJson).apply {
            val tiers = getJSONArray("tiers")
            tiers.put(JSONObject("""{"id":"br_extra_01","markets":["br"],"amount":{"us":0.02,"br":0.1},"threshold":{"watch":6},"payout":{"lifetimeApiLimit":1}}"""))
            tiers.put(JSONObject("""{"id":"br_extra_02","markets":["br"],"amount":{"us":0.2,"br":1},"threshold":{"watch":12},"payout":{"lifetimeApiLimit":1}}"""))
        }.toString()
    private fun parse(raw: String, market: AppMarket = AppMarket.BRAZIL) =
        requireNotNull(WithdrawConfigLoader.parseOrNull(raw, AppLanguage.PORTUGUESE_BR, market = market))

    @Test
    fun onlineBrazilConfigAddsTwoCorrectlyMappedOneTimeTiers() {
        val tiers = parse(onlineJson).tiers
        val low = tiers.single { it.id == "br_extra_01" }
        val high = tiers.single { it.id == "br_extra_02" }
        assertEquals(0.02, low.amount, 0.000001)
        assertEquals(0.1, low.prices!!.br, 0.000001)
        assertEquals(6, low.threshold.watch)
        assertEquals(2, low.payout!!.serviceTierIndex)
        assertEquals(0.2, high.amount, 0.000001)
        assertEquals(1.0, high.prices!!.br, 0.000001)
        assertEquals(12, high.threshold.watch)
        assertEquals(3, high.payout!!.serviceTierIndex)
        for (tier in listOf(low, high)) {
            assertEquals(1, tier.payout!!.lifetimeApiLimit)
            assertNull(tier.payout.effectiveDailyApiLimit(1))
            assertFalse(tier.lotteryGated)
        }
        assertEquals(parse(prodJson).tiers, tiers.filterNot { it.id.startsWith("br_extra_") })
    }

    @Test
    fun otherMarketsAndProductionDefaultsDoNotIncludeExtras() {
        for (market in AppMarket.entries.filterNot { it == AppMarket.BRAZIL }) {
            assertEquals(parse(prodJson, market), parse(onlineJson, market))
        }
        assertFalse(parse(prodJson).tiers.any { it.id.startsWith("br_extra_") })
    }

    @Test
    fun onlineGroupWithoutNewTiersKeepsOriginalTiers() {
        val config = WithdrawConfigLoader.parseOrNull(
            prodJson, AppLanguage.PORTUGUESE_BR, regionalDefaultsJson = prodJson,
        )!!
        assertFalse(config.tiers.any { it.id.startsWith("br_extra_") })
    }

    @Test
    fun missingMarketFilterCannotExposeBrazilIdsElsewhereOrRemoveLifetimeLimit() {
        val root = JSONObject(onlineJson)
        val tiers = root.getJSONArray("tiers")
        for (i in 0 until tiers.length()) {
            val tier = tiers.getJSONObject(i)
            if (tier.getString("id").startsWith("br_extra_")) {
                tier.remove("markets")
                tier.getJSONObject("payout").put("lifetimeApiLimit", 99)
            }
        }
        assertFalse(parse(root.toString(), AppMarket.UNITED_STATES).tiers.any { it.id.startsWith("br_extra_") })
        assertTrue(parse(root.toString()).tiers.filter { it.id.startsWith("br_extra_") }.all { it.payout!!.lifetimeApiLimit == 1 })
    }

    @Test
    fun packagePaymentMappingsPreserveExistingIndicesAndAppendSevenAndEight() {
        val tiers = JSONObject(asset("src/main/assets/payout/payout_service_config.json")).getJSONObject("tiers")
        for (environment in listOf("dev", "prod")) {
            fun ids(region: String): List<Int> {
                val values = tiers.getJSONObject(region).getJSONObject(environment).getJSONArray("tiers")
                return (0 until values.length()).map { values.getJSONObject(it).getInt("tierId") }
            }
            assertEquals(listOf(1, 2, 7, 8), ids("brazil"))
            assertEquals(listOf(3, 4), ids("indonesia"))
            assertEquals(listOf(5, 6), ids("unitedStates"))
        }
    }
}
