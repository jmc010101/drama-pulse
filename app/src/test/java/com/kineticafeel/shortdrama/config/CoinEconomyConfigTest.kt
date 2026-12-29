package com.kineticafeel.shortdrama.config

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

class CoinEconomyConfigTest {
    private val assets = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
        .map { File(it, "app/src/main/assets/reward") }
        .first { it.isDirectory }
    private val settings = File(assets, "coin_economy_config.json")
    private val timings = File(assets, "reward_config.json").readText()

    @Test
    fun firstStartUsesPackagedMarketConfigs() {
        assertTrue("Package the initial coin economy rules", settings.isFile)
        val config = resolver().resolve().config

        assertEquals(20_000L, config.exchange.minimumCoins)
        assertEquals(100L, config.exchange.step)
        assertDecimal("45.453", config.exchange.ecpm("us"))
        assertDecimal("11.045", config.exchange.ecpm("br"))
        assertDecimal("6.583", config.exchange.ecpm("id"))
        assertDecimal("1", config.exchange.ecpm("mx"))
        assertEquals(listOf(500L, 750L, 1_000L, 1_500L, 1_500L, 2_000L, 3_000L), config.rewards.checkIn)
        assertNotNull(config.spin.prizes("us"))
        assertNull(config.spin.prizes("mx"))
        assertDecimal("25000", config.cashPool.poolAmount("br"))
        assertNull(config.cashPool.poolAmount("mx"))
        assertEquals(JSONObject(settings.readText()).getString("interactive_ad_url_us"), config.interactiveAd.url("us"))
        assertDecimal("5", config.interactiveAd.ecpm("us"))
        for (market in listOf("br", "id")) {
            assertNull(config.interactiveAd.url(market))
            assertNull(config.interactiveAd.ecpm(market))
        }
        for (market in listOf("us", "br", "id")) {
            val link = "https://okspin.example/$market?did={gaid}"
            val enabled = resolver().resolve(remote = mapOf("interactive_ad_url_$market" to link)).config
            assertEquals(link, enabled.interactiveAd.url(market))
            assertDecimal("5", enabled.interactiveAd.ecpm(market))
        }
        assertNull(config.interactiveAd.url("mx"))
        assertNull(config.interactiveAd.ecpm("mx"))
        assertEquals(5, config.interactiveAd.dailyLimit)
    }

    @Test
    fun validPartialRemoteValuesOverrideOnlyTheirFieldsAndPersistAcrossRestart() {
        val resolver = resolver()
        val online = resolver.resolve(remote = mapOf(
            "coin_base_reward_config" to """{"box":2300,"total_drama":[100,200,300,400,500]}""",
            "coin_reward_doubling_enabled" to "false",
            "coin_exchange_min_coins" to "24600",
            "coin_exchange_user_share_ratio" to "0.7",
            "coin_exchange_ecpm_by_market" to """{"US":9.257}""",
            "interactive_ad_url_br" to "https://okspin.example/play?gaid={gaid}",
            "interactive_ad_ecpm_br" to "11",
            "interactive_ad_reward_coins" to "800",
            "interactive_ad_daily_reward_limit" to "9",
        ))
        val config = online.config

        assertEquals(2_300L, config.rewards.box)
        assertEquals(1_000L, config.rewards.watchRing)
        assertEquals(listOf(100L, 200L, 300L, 400L, 500L), config.rewards.totalDrama)
        assertFalse(config.doublingEnabled)
        assertEquals(24_600L, config.exchange.minimumCoins)
        assertDecimal("0.7", config.exchange.shareRatio)
        assertDecimal("9.257", config.exchange.ecpm("us"))
        assertDecimal("11.045", config.exchange.ecpm("br"))
        assertEquals("https://okspin.example/play?gaid={gaid}", config.interactiveAd.url("BR"))
        assertEquals(resolver.resolve().config.interactiveAd.url("us"), config.interactiveAd.url("us"))
        assertDecimal("11", config.interactiveAd.ecpm("br"))
        assertNull(config.interactiveAd.ecpm("mx"))
        assertEquals(800L, config.interactiveAd.rewardCoins)
        assertEquals(9, config.interactiveAd.dailyLimit)
        assertEquals(config, resolver().resolve(cached = online.cacheJson).config)
    }

    @Test
    fun latestValidOkSpinDailyLimitReplacesTheCachedValue() {
        val key = "interactive_ad_daily_reward_limit"
        val resolver = resolver()
        val previous = resolver.resolve(cached = """{"interactive_ad_daily_reward_limit":10}""")
        assertEquals(10, previous.config.interactiveAd.dailyLimit)

        val updated = resolver.resolve(previous.cacheJson, mapOf(key to "2"))
        assertEquals(2, updated.config.interactiveAd.dailyLimit)
        assertEquals(2, JSONObject(updated.cacheJson).getInt(key))
        assertEquals(2, resolver.resolve(cached = updated.cacheJson).config.interactiveAd.dailyLimit)

        for (invalid in listOf("-1", "0", "1.5", "null", "2147483648")) {
            val fallback = resolver.resolve(updated.cacheJson, mapOf(key to invalid))
            assertEquals(2, fallback.config.interactiveAd.dailyLimit)
            assertEquals(updated.cacheJson, fallback.cacheJson)
            assertTrue(key in fallback.rejectedKeys)
        }
    }

    @Test
    fun explicitEmptyLinkDisablesOnlyTheConfiguredMarket() {
        val config = resolver().resolve(remote = mapOf(
            "interactive_ad_url_us" to "https://okspin.example/us",
            "interactive_ad_url_br" to "",
            "interactive_ad_url_mx" to "https://okspin.example/mx",
        )).config

        assertEquals("https://okspin.example/us", config.interactiveAd.url("us"))
        assertDecimal("5", config.interactiveAd.ecpm("us"))
        assertNull(config.interactiveAd.ecpm("br"))
        assertNull(config.interactiveAd.ecpm("mx"))
    }

    @Test
    fun legacyGlobalLinkCannotEnableAMarketWithoutItsOwnLink() {
        val legacyUrl = "https://okspin.example/legacy"
        val result = resolver().resolve(
            cached = """{"interactive_ad_url":"$legacyUrl"}""",
            remote = mapOf("interactive_ad_url" to legacyUrl, "interactive_ad_ecpm_mx" to "7"),
        )

        assertNull(result.config.interactiveAd.url("mx"))
        assertNull(result.config.interactiveAd.ecpm("mx"))
        assertEquals(resolver().resolve().config.interactiveAd.url("us"), result.config.interactiveAd.url("us"))
        assertFalse(JSONObject(result.cacheJson).has("interactive_ad_url"))
    }

    @Test
    fun emptyRemoteOkSpinLinkClearsCachedLinkAndStaysDisabledOnRestart() {
        val resolver = resolver()
        val urlKey = "interactive_ad_url_br"
        val url = "https://okspin.example/play"
        val initial = resolver.resolve(remote = mapOf(urlKey to url))

        val missing = resolver.resolve(initial.cacheJson)
        assertEquals(url, missing.config.interactiveAd.url("br"))

        val cleared = resolver.resolve(initial.cacheJson, mapOf(urlKey to ""))
        assertNull(cleared.config.interactiveAd.url("br"))
        assertNull(cleared.config.interactiveAd.ecpm("br"))
        assertEquals("", JSONObject(cleared.cacheJson).getString(urlKey))
        assertNull(resolver.resolve(cleared.cacheJson).config.interactiveAd.url("br"))

        val reopened = resolver.resolve(cleared.cacheJson, mapOf(urlKey to url))
        assertEquals(url, reopened.config.interactiveAd.url("br"))
        assertDecimal("5", reopened.config.interactiveAd.ecpm("br"))
    }

    @Test
    fun malformedRemoteFieldsPreserveLastValidValuesWithoutDroppingValidSiblings() {
        val resolver = resolver()
        val previous = resolver.resolve(remote = mapOf(
            "coin_base_reward_config" to """{"box":1777}""",
            "coin_exchange_ecpm_by_market" to """{"id":7.25}""",
            "cash_prize_pool_config" to """{"qualifying_episode_count":8}""",
            "interactive_ad_url_id" to "https://okspin.example/offer",
        ))
        val updated = resolver.resolve(previous.cacheJson, mapOf(
            "coin_base_reward_config" to """{"box":1e999,"welcome":1260,"check_in":[700]}""",
            "coin_exchange_ecpm_by_market" to """{"id":NaN,"br":21}""",
            "cash_prize_pool_config" to """{"qualifying_episode_count":0,"initial_multiplier":1.6}""",
            "interactive_ad_url_id" to "javascript:play()",
        ))

        assertEquals(1_777L, updated.config.rewards.box)
        assertEquals(1_260L, updated.config.rewards.welcome)
        assertEquals(previous.config.rewards.checkIn, updated.config.rewards.checkIn)
        assertDecimal("7.25", updated.config.exchange.ecpm("id"))
        assertDecimal("21", updated.config.exchange.ecpm("br"))
        assertEquals(8, updated.config.cashPool.qualifyingEpisodes)
        assertDecimal("1.6", updated.config.cashPool.initialMultiplier)
        assertEquals("https://okspin.example/offer", updated.config.interactiveAd.url("id"))
        assertTrue("interactive_ad_url_id" in updated.rejectedKeys)
        assertEquals(updated.config, resolver.resolve(cached = updated.cacheJson).config)
        assertTrue("Invalid values must be reported", updated.rejectedKeys.contains("coin_base_reward_config.box"))
    }

    @Test
    fun marketOverridesAndFeatureSwitchesIndependentlyControlActivityAvailability() {
        val remote = mapOf(
            "exchange_bonus_spin_prizes_by_market" to
                """{"mx":[{"amount":1.2,"probability":20},{"amount":3.4,"probability":80}],"us":null}""",
            "cash_prize_pool_config" to
                """{"pool_amount_by_market":{"mx":125000,"br":null},"task_rewards":{"cash_pool_watch_time":{"base_coins":3000,"multiplier_delta":0.25}}}""",
            "interactive_ad_url_id" to "https://okspin.example/offer",
            "interactive_ad_entry_enabled" to "false",
        )
        val settings = resolver().resolve(remote = remote)
        val config = settings.config

        assertNull(config.spin.prizes("us"))
        assertDecimal("3.4", config.spin.prizes("mx")?.last()?.amount)
        assertDecimal("125000", config.cashPool.poolAmount("mx"))
        assertNull(config.cashPool.poolAmount("br"))
        assertEquals(3_000L, config.cashPool.tasks.getValue("cash_pool_watch_time").baseCoins)
        assertDecimal("0.25", config.cashPool.tasks.getValue("cash_pool_watch_time").multiplierDelta)
        assertNull(config.interactiveAd.ecpm("id"))
        assertEquals(config.cashPool, CashPrizePoolConfig.fromJson(config.cashPool.toJson()))

        val overrides = resolver().resolve(settings.cacheJson, mapOf(
            "exchange_bonus_spin_enabled" to "false",
            "cash_prize_pool_event_enabled" to "false",
            "interactive_ad_entry_enabled" to "true",
        )).config
        assertNull(overrides.spin.prizes("mx"))
        assertNull(overrides.cashPool.poolAmount("mx"))
        assertDecimal("5", overrides.interactiveAd.ecpm("id"))
    }

    @Test
    fun obsoleteKeysCannotOverrideFixedRulesAndOtherTimingsRemainConfigurable() {
        val bundle = JSONObject(settings.readText()).apply {
            put("coin_exchange_step", 250)
            getJSONObject("coin_exchange_ecpm_by_market").put("default", 90)
            put("exchange_bonus_spin_daily_limit", 6)
            put("interactive_ad_minimum_play_seconds", 18)
            getJSONObject("cash_prize_pool_config").apply {
                put("start_date", "2031-05-10")
                put("period_days", 3)
                put("watch_fraction", 0.83)
                getJSONObject("task_rewards").getJSONObject("cash_pool_watch_time").apply {
                    put("group_size", 75_000)
                    put("daily_limit", 7)
                }
            }
        }
        val timers = JSONObject(timings).apply {
            getJSONObject("chest").put("dailyDrawLimit", 9).put("countdownSeconds", 15)
            getJSONObject("dramaReward").put("countdownSeconds", 48)
        }
        val config = CoinEconomyConfigResolver(bundle.toString(), timers.toString()).resolve().config

        assertEquals(100L, config.exchange.step)
        assertDecimal("1", config.exchange.ecpm("mx"))
        assertEquals(3, config.spin.dailyLimit)
        assertEquals(30_000L, config.interactiveAd.minimumPlayMillis)
        assertEquals(9, config.chestDailyLimit)
        assertEquals(15_000L, config.chestCooldownMillis)
        assertEquals(48_000L, config.watchRingDurationMillis)
        assertEquals(LocalDate.parse("2026-12-01"), config.cashPool.startsOn)
        assertEquals(7, config.cashPool.periodDays)
        assertEquals(75_000L, config.cashPool.tasks.getValue("cash_pool_watch_time").groupSize)
        assertEquals(7, config.cashPool.tasks.getValue("cash_pool_watch_time").dailyLimit)
    }

    @Test
    fun malformedPrizeAndParticipantArraysCannotReplacePreviouslyValidatedRules() {
        val resolver = resolver()
        val initial = resolver.resolve(remote = mapOf(
            "exchange_bonus_spin_prizes_by_market" to """{"us":[{"amount":18,"probability":1}]}""",
            "cash_prize_pool_config" to """{"simulated_participant_ranges":{"min":[8,16],"max":[12,20]}}""",
        ))
        val invalid = resolver.resolve(initial.cacheJson, mapOf(
            "exchange_bonus_spin_prizes_by_market" to """{"us":[{"amount":9,"probability":0}],"br":[{"amount":-1,"probability":1}]}""",
            "cash_prize_pool_config" to """{"simulated_participant_ranges":{"min":[10,12],"max":[9]}}""",
        ))

        assertDecimal("18", invalid.config.spin.prizes("us")?.single()?.amount)
        assertDecimal("0.05", invalid.config.spin.prizes("br")?.first()?.amount)
        assertEquals(8..12, invalid.config.cashPool.participantRange(0))
        assertEquals(16..20, invalid.config.cashPool.participantRange(6))
        assertEquals(setOf(
            "exchange_bonus_spin_prizes_by_market.us",
            "exchange_bonus_spin_prizes_by_market.br",
            "cash_prize_pool_config.simulated_participant_ranges",
        ), invalid.rejectedKeys)
    }

    @Test
    fun malformedScalarWithTrailingContentCannotOverwriteValidCache() {
        val resolver = resolver()
        val initial = resolver.resolve(remote = mapOf("coin_exchange_min_coins" to "23000"))
        val invalid = resolver.resolve(initial.cacheJson, mapOf("coin_exchange_min_coins" to "25000 26000"))

        assertEquals(23_000L, invalid.config.exchange.minimumCoins)
        assertTrue("Reject the complete malformed value", "coin_exchange_min_coins" in invalid.rejectedKeys)
    }

    @Test
    fun invalidNumericOffersPreserveLastUsableExchangeTermsAndApplySiblingFields() {
        val source = resolver()
        val previous = source.resolve(remote = mapOf("coin_exchange_ecpm_by_market" to """{"us":20.75,"br":9.1}""",
            "coin_exchange_user_share_ratio" to "0.6"))
        val invalid = source.resolve(previous.cacheJson, mapOf(
            "coin_exchange_ecpm_by_market" to """{"us":1000000000000000000,"br":0.000000001,"id":7.83}""",
            "coin_exchange_user_share_ratio" to "1e999",
            "coin_base_reward_config" to """{"welcome":1876}""",
        )).config
        assertDecimal("20.75", invalid.exchange.ecpm("us"))
        assertDecimal("9.1", invalid.exchange.ecpm("br"))
        assertDecimal("7.83", invalid.exchange.ecpm("id"))
        assertDecimal("0.6", invalid.exchange.shareRatio)
        assertEquals(1876L, invalid.rewards.welcome)
    }

    @Test
    fun periodSnapshotKeepsExactDecimalAmountsAcrossAndroidJsonRoundTrip() {
        val config = resolver().resolve(remote = mapOf(
            "cash_prize_pool_config" to
                """{"pool_amount_by_market":{"br":24999.1234567890123},"initial_multiplier":1.123456789012345678,"simulated_participant_multiplier":2.475}""",
        )).config.cashPool
        val snapshot = JSONObject(config.toJson())

        assertEquals("24999.1234567890123", snapshot.getJSONObject("pool_amount_by_market").get("br"))
        assertEquals("1.123456789012345678", snapshot.get("initial_multiplier"))
        assertFalse(snapshot.has("simulated_participant_multiplier"))
        assertEquals(config, CashPrizePoolConfig.fromJson(snapshot.toString()))
    }

    @Test
    fun groupOverridesAreCachedAndLegacyCashPoolScheduleFieldsAreDropped() {
        val source = resolver()
        val configured = source.resolve(remote = mapOf("cash_prize_pool_config" to
            """{"start_date":"2026-12-02","period_days":5,"watch_fraction":0.78,"task_rewards":
                {"cash_pool_watch_time":{"group_size":123000,"daily_limit":8}}}"""))
        val pool = configured.config.cashPool
        assertEquals(LocalDate.parse("2026-12-01"), pool.startsOn)
        assertEquals(7, pool.periodDays)
        val cachedPool = JSONObject(configured.cacheJson).getJSONObject("cash_prize_pool_config")
        assertEquals(setOf("task_rewards"), cachedPool.keys().asSequence().toSet())
        assertEquals(123000L, pool.tasks.getValue("cash_pool_watch_time").groupSize)
        assertEquals(8, pool.tasks.getValue("cash_pool_watch_time").dailyLimit)
        assertEquals(pool, source.resolve(configured.cacheJson, mapOf("cash_prize_pool_config" to
            """{"period_days":0,"watch_fraction":2,"task_rewards":{"cash_pool_watch_time":{"daily_limit":-1}}}""")).config.cashPool)
    }

    @Test
    fun tierAmountsAndCheckInUseLatestValidValuesThenCacheThenBundle() {
        val resolver = resolver()
        val first = resolver.resolve(remote = mapOf("coin_base_reward_config" to
            """{"total_drama":[6200,9100,1000,1000,1000],
                "unlock_drama":[3200,3310,3420,3530,3650],"box_reward":[2200,2400,2600,2800,3000],
                "check_in":[900,901,902,903,904,905,906]}"""))
        val updated = resolver.resolve(first.cacheJson, mapOf("coin_base_reward_config" to
            """{"total_drama":[1200,2400],"unlock_drama":[1,2,3,4,0],
                "box_reward":[3300,3400,3500,3600,3700],"check_in":[109,110,111,112,113,114,115]}"""))
        val cached = JSONObject(updated.cacheJson).getJSONObject("coin_base_reward_config")

        assertEquals(listOf(6200L, 9100L, 1000L, 1000L, 1000L), updated.config.rewards.totalDrama)
        assertEquals(listOf(3200L, 3310L, 3420L, 3530L, 3650L), updated.config.rewards.unlockDrama)
        assertEquals(listOf(3300L, 3400L, 3500L, 3600L, 3700L), updated.config.rewards.boxReward)
        assertEquals(6200L, cached.getJSONArray("total_drama").getLong(0))
        assertEquals(5, cached.getJSONArray("total_drama").length())
        assertEquals(3200L, cached.getJSONArray("unlock_drama").getLong(0))
        assertEquals(3300L, cached.getJSONArray("box_reward").getLong(0))
        assertTrue("coin_base_reward_config.total_drama" in updated.rejectedKeys)
        assertTrue("coin_base_reward_config.unlock_drama" in updated.rejectedKeys)
        assertEquals(listOf(109L, 110L, 111L, 112L, 113L, 114L, 115L), updated.config.rewards.checkIn)
        assertEquals(1000L, updated.config.rewards.welcome)
        assertEquals(updated.config, resolver.resolve(cached = updated.cacheJson).config)
        assertEquals(updated.config, resolver.resolve(updated.cacheJson, mapOf(
            "coin_base_reward_config" to """{"check_in":[800,900,1000,1100,1200,1300,null]}""",
        )).config)
    }

    @Test
    fun watchAdsCoinsCacheKeepsOrderAndAcceptsAnExplicitEmptySchedule() {
        val resolver = resolver()
        val key = "coin_base_reward_config"
        val field = "watch_ads_earn_cash"
        assertEquals(List(20) { 1000L }, resolver.resolve().config.rewards.watchAdsEarnCash)
        val custom = resolver.resolve(remote = mapOf(key to """{"watch_ads_earn_cash":[240,1200,400]}"""))
        assertEquals("[240,1200,400]", JSONObject(custom.cacheJson).optJSONObject(key)?.optJSONArray(field)?.toString())

        assertEquals(listOf(240L, 1200L, 400L), custom.config.rewards.watchAdsEarnCash)

        val invalid = resolver.resolve(custom.cacheJson, mapOf(key to """{"watch_ads_earn_cash":[500,0,900]}"""))
        assertEquals("[240,1200,400]", JSONObject(invalid.cacheJson).optJSONObject(key)?.optJSONArray(field)?.toString())
        assertTrue("$key.$field" in invalid.rejectedKeys)

        val disabled = resolver.resolve(invalid.cacheJson, mapOf(key to """{"watch_ads_earn_cash":[]}"""))
        assertTrue(disabled.config.rewards.watchAdsEarnCash.isEmpty())
        assertEquals("[]", JSONObject(disabled.cacheJson).optJSONObject(key)?.optJSONArray(field)?.toString())
        assertEquals(disabled.config, resolver.resolve(disabled.cacheJson).config)
    }

    @Test
    fun oldTierObjectsPreserveTheirCoinAmountsWithoutPersistingTheirTargets() {
        val checked = resolver().resolve(cached = """{"coin_base_reward_config":{"total_drama":[
            {"target":2,"coins":610},{"target":4,"coins":720},{"target":6,"coins":830},
            {"target":8,"coins":940},{"target":9,"coins":1050}]}}""")
        val amounts = JSONObject(checked.cacheJson).getJSONObject("coin_base_reward_config").getJSONArray("total_drama")
        assertEquals(610L, amounts.getLong(0))
        assertEquals(1050L, amounts.getLong(4))
    }

    @Test
    fun oldCachedConfigCannotRestoreRetiredKeys() {
        val stale = """{"coin_exchange_step":999,"coin_exchange_ecpm_by_market":{"default":9},
            "exchange_bonus_spin_daily_limit":2,
            "interactive_ad_minimum_play_seconds":4,"cash_prize_pool_config":{"start_date":"2030-01-01",
            "period_days":2,"watch_fraction":0.1,"simulated_participant_multiplier":4}}"""
        val resolved = resolver().resolve(cached = stale)
        assertEquals("{}", resolved.cacheJson)
        assertEquals(100L, resolved.config.exchange.step)
        assertDecimal("1", resolved.config.exchange.ecpm("mx"))
        assertEquals(3, resolved.config.spin.dailyLimit)
        assertEquals(5, resolved.config.interactiveAd.dailyLimit)
        assertEquals(30_000L, resolved.config.interactiveAd.minimumPlayMillis)
        assertEquals(7, resolved.config.cashPool.periodDays)
    }

    private fun resolver() = CoinEconomyConfigResolver(settings.readText(), timings)

    private fun assertDecimal(expected: String, actual: BigDecimal?) {
        assertEquals(expected, actual?.stripTrailingZeros()?.toPlainString())
    }
}
