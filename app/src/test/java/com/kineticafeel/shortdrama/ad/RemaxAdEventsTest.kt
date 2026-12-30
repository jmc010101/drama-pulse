package com.kineticafeel.shortdrama.ad

import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import com.remax.ads.AdConfig
import com.remax.ads.AdFormat
import com.remax.ads.Event
import com.remax.ads.Placement
import com.remax.ads.Platform
import com.remax.ads.Preloading
import com.remax.ads.ShowResult
import net.corekit.metrics.data.AdDisplayAttempt
import net.corekit.metrics.data.AdDisplayTracking
import com.remax.ads.FrequencyStatus.Blocker
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import net.corekit.core.ads.RevenueAdData
import net.corekit.core.ads.RevenueAdManager
import net.corekit.core.ads.RevenueAdReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 通过 SDK 公开的 EventSink 入口核对分发、竞价归因与老版本投放目标，不依赖真实网络。 */
class RemaxAdEventsTest {
    private val preferences = FakeSharedPreferences()
    private val config = mutableMapOf<String, String>()
    private val goals = mutableListOf<String>()
    private val targets = RemaxAdTargets(preferences, config::get) { goals += it }
    private val history = AdInteractions()
    private val general = mutableListOf<Pair<String, Map<String, Any>>>()
    private val thinking = mutableListOf<Pair<String, Map<String, Any>>>()
    private val host = mutableListOf<RevenueAdData>()
    private val clicks = mutableListOf<Map<String, Any>>()
    private val externalClicks = mutableListOf<RevenueAdData>()
    private val bridge = RemaxAdEvents(
        targets = targets,
        history = history,
        counterStore = preferences,
        onAdRevenue = { host += it },
        onAdClick = { clicks += it },
        onExternalClick = { externalClicks += it },
        report = { name, fields -> general += name to fields },
        reportByName = { reporter, name, fields ->
            assertEquals("ThinkingData", reporter)
            thinking += name to fields
        },
    )

    /** 以相同广告位、不同会话构造曝光，区分宿主 position 与平台提供的来源信息。 */
    private fun fields(id: String, format: String = "Interstitial", value: Double = 0.012345) = mapOf(
        "session_id" to id,
        "position" to AdPositions.EPISODE,
        "ad_format" to format,
        "ad_platform" to "TopOn",
        "ad_unit_name" to "unit",
        "value" to value,
        "currency" to "USD",
    )

    @Test fun startupReportsDisabledGooglePolicyOnceExceptForExistingPools() = runTest {
        val inventory = RemaxInventoryEvents(bridge, this) { 0L }
        val managed = Placement(Platform.ADMOB, AdFormat.INTERSTITIAL)
        val disabled = Placement(Platform.GAM, AdFormat.INTERSTITIAL)
        val enabled = Placement(Platform.GAM, AdFormat.OPEN)
        val missing = Placement(Platform.GAM, AdFormat.REWARDED)
        val config = AdConfig(
            units = mapOf(managed to listOf("one"), disabled to listOf("two", "three"),
                enabled to listOf("four"), missing to listOf("")),
            preload = mapOf(managed to Preloading(), disabled to Preloading(false, 3),
                enabled to Preloading(true), missing to Preloading()),
        )
        val pool = mapOf("pool_id" to "p", "ad_format" to "Interstitial", "ad_unit_name" to "one",
            "ad_platform" to "Admob", "ad_buff_size" to 2)
        inventory.record(Event.POOL_START.wire, pool)
        inventory.record(Event.POOL_STOP.wire, pool)
        repeat(2) { inventory.reportInitialDisabledPools(config) }
        yield()
        val stop = general.single { it.first == Event.POOL_STOP.wire }.second
        assertEquals("GAM", stop["ad_platform"])
        assertEquals("two", stop["ad_unit_name"])
        assertEquals(3, stop["ad_buff_size"])
    }

    @Test fun officialPoolOnlyCountsFirstResultOfEachActiveAttempt() = runTest {
        config["adfill_target_fpu"] = """[{"name":"filled","ad_types":["IV"],"fpu":1}]"""
        var now = 0L
        val inventory = RemaxInventoryEvents(bridge, this) { now }
        val pool = mapOf("pool_id" to "one", "ad_format" to "Interstitial", "ad_unit_name" to "unit",
            "ad_platform" to "Admob", "ad_buff_size" to 2)
        fun result(value: String, active: Boolean = true) =
            inventory.record("ad_preload_result", pool + mapOf("pool_active" to active, "result" to value))
        inventory.record(Event.POOL_START.wire, pool)
        now = 1001L
        result("failed")
        now = 1300L
        result("loaded", active = false)
        result("loaded")
        result("loaded")
        inventory.record("ad_preload_take", pool + ("result" to "taken"))
        inventory.record(Event.EXHAUSTED.wire, pool)
        result("loaded")
        inventory.record(Event.EXHAUSTED.wire, pool)
        inventory.record(Event.POOL_STOP.wire, pool)
        result("loaded")
        inventory.record("ad_discarded", pool + ("reason" to "released"))
        inventory.record("ad_discarded", pool + ("reason" to "expired"))
        inventory.record("ad_impression", fields("duplicate"))
        yield()
        assertEquals(listOf("filled", "filled"), goals)
        assertEquals(listOf("ad_start_load", "ad_load_fail", "ad_start_load", "ad_loaded",
            "ad_start_load", "ad_loaded", "ad_start_load", "ad_timeout_cache"), general.map { it.first })
        assertEquals(2, general[1].second["pass_time"])
        assertEquals(1, general[3].second["pass_time"])
        val ids = general.take(7).map { it.second["request_id"] }
        assertEquals(4, ids.distinct().size)
        for (start in listOf(0, 2, 4)) assertEquals(ids[start], ids[start + 1])
        assertTrue(host.isEmpty())
        assertTrue(thinking.isEmpty())
    }

    private class Collector : RevenueAdReporter {
        val records = mutableListOf<RevenueAdData>()
        override fun reportAdRevenue(adRevenueData: RevenueAdData) {
            records += adRevenueData
        }
    }

    @Test fun onlyFirstImpressionSettlesAndKeepsRevenueAttribution() {
        val adjust = Collector()
        val firebase = Collector()
        val data = fields("paid") + mapOf(
            "ad_source" to "network", "ad_source_placement" to "scenario", "ad_source_id" to "source",
        )
        RevenueAdManager.addReporter(adjust)
        RevenueAdManager.addReporter(firebase)
        try {
            // 同一会话重复回调以及迟到对账均不能再次上报 Firebase、Adjust 或入账。
            repeat(2) { bridge.record("ad_impression", data) }
            bridge.record("ad_revenue_adjusted", data + mapOf("previous_value" to 0.012345, "value" to 0.02))
        } finally {
            RevenueAdManager.removeReporter(adjust)
            RevenueAdManager.removeReporter(firebase)
        }
        // 只有付费回调，不能推断还收到了独立的平台曝光回调。
        assertEquals(listOf("ad_impression", "ad_revenue_adjusted"), thinking.map { it.first })
        assertEquals(1, preferences.getInt("topon_interstitial_ad_total_shows", 0))
        assertTrue(general.isEmpty())
        val revenue = host.single()
        assertEquals(revenue, firebase.records.single())
        assertEquals(revenue, adjust.records.single())
        assertEquals(0.012345, revenue.revenue.value, 0.0)
        assertEquals("USD", revenue.revenue.currencyCode)
        assertEquals("network", revenue.adRevenueNetwork)
        assertEquals("unit", revenue.adRevenueUnit)
        assertEquals("source", revenue.adSourceId)
        assertEquals("scenario", revenue.adRevenuePlacement)
    }

    @Test fun platformImpressionIsIndependentOfPaidAndUsesTheFinalCandidate() = runTest {
        val diagnostics = RemaxInventoryEvents(bridge, this) { 0L }
        fun raw(id: String, unit: String = "unit") {
            // ReMax 的 platform_callback 只有会话、平台和单元，曝光形态应从最终展示取得。
            val attrs = fields(id) - "ad_format" - "value" - "currency"
            diagnostics.record("platform_callback", attrs + mapOf("callback" to "impression", "ad_unit_name" to unit))
        }
        for (id in listOf("first", "late", "paidOnly", "otherUnit")) {
            trackAdRequest(AdPositions.EPISODE, AdFormat.OPEN) { bridge.record("ad_position", fields(id, "Splash")) }
        }
        repeat(2) { raw("first") }
        // 顺延前单元即使已被释放，ReMax 也会先记录它的迟到诊断。不能覆盖已到达的赢家曝光。
        raw("first", "failed-candidate")
        raw("otherUnit", "failed-candidate")
        diagnostics.record("platform_callback", fields("paidOnly") + ("callback" to "paid"))
        yield()
        for (id in listOf("first", "late", "paidOnly", "otherUnit")) bridge.record("ad_impression", fields(id))
        assertEquals(listOf("first"), thinking.filter { it.first == "ad_sdk_impression" }.map { it.second["session_id"] })
        repeat(2) { raw("late") }
        raw("first")
        yield()
        val sdk = thinking.filter { it.first == "ad_sdk_impression" }.map { it.second }
        assertEquals(listOf("first", "late"), sdk.map { it["session_id"] })
        assertTrue(sdk.all { it["ad_format"] == "Splash" && it["actual_ad_format"] == "Interstitial" })
        assertTrue(sdk.none { "value" in it || "number" in it })
        assertEquals(4, host.size)
        assertEquals(4, general.size)
    }

    @Test fun userReleaseBeforeNativeExposureReportsOneCloseAndNoRevenue() {
        val failure = fields("early", "Native") - "value" - "currency" +
            mapOf("ad_platform" to "GAM", "reason" to "released_before_impression", "Is_Preloading" to false)
        assertNull(history.manualClose("early"))
        bridge.record("ad_show_fail", failure)
        bridge.record("ad_close", failure)
        bridge.record("ad_show_fail", failure + ("session_id" to "late"))
        val after = history.manualClose("late")
        assertEquals("FullNative", after?.get("ad_format"))
        assertNull(history.manualClose("late"))
        bridge.record("ad_show_fail", failure + ("session_id" to "destroyed"))
        assertEquals(listOf("ad_show_fail", "ad_close", "ad_show_fail", "ad_show_fail"), general.map { it.first })
        assertTrue("reason" !in general[1].second)
        assertEquals(0.0, general[1].second["value"])
        assertEquals("", general[1].second["currency"])
        assertEquals(false, general[1].second["Is_Preloading"])
        assertTrue(host.isEmpty())
        assertTrue(thinking.isEmpty())
    }

    @Test fun lateAdjustmentOnlyUpdatesSubsequentInteractionsOfTheSameSession() {
        val data = fields("updated", value = 0.0) + ("revenue_status" to "timeout_zero")
        bridge.record("ad_impression", data)
        bridge.record("ad_revenue_adjusted", data + mapOf("value" to 0.021, "currency" to "EUR", "ad_source" to "late"))
        bridge.record("ad_click", data - "value" - "currency")
        bridge.record("ad_close", data - "value" - "currency")
        bridge.record("ad_click", fields("unrelated") - "value" - "currency")
        assertEquals(listOf(0.021, 0.021, 0.0), general.map { it.second["value"] })
        assertEquals(listOf("EUR", "EUR", "USD"), general.map { it.second["currency"] })
        assertEquals(listOf("late", "late", ""), general.map { it.second["ad_source"] })
        assertEquals(0.0, host.single().revenue.value, 0.0)
        assertEquals(1, thinking.count { it.first == "ad_impression" })
    }

    @Test fun reportingOneGoalCannotSuppressOtherGoalsForTheSameImpression() {
        val sent = mutableListOf<String>()
        config["AD_Count2"] = """[{"name":"broken","ipu":1,"ecpm":0,"ad_types":["IV"]},{"name":"next","ipu":1,"ecpm":0,"ad_types":["IV"]}]"""
        config["adtarget_total_revenue"] = """[{"name":"paid","revenue":0.001,"ad_types":["IV"]}]"""
        val isolated = RemaxAdTargets(preferences, config::get) {
            if (it == "broken") error("delivery failed")
            sent += it
        }
        val events = RemaxAdEvents(isolated, { host += it }, reportByName = { _, _, _ -> }, reportRevenue = {})
        events.record("ad_impression", fields("target"))
        assertEquals(listOf("next", "paid"), sent)
        assertEquals(1, host.size)
    }

    @Test fun missingSourceRetainsTheLegacyEventSchema() {
        val google = fields("google") + ("ad_platform" to "Admob")
        bridge.record("ad_loaded", google)
        bridge.record("ad_load_fail", google)
        bridge.record("ad_loaded", fields("pag") + ("ad_platform" to "Pangle"))
        bridge.record("ad_reward_earned", fields("reward", "Rewarded"))
        bridge.record("ad_cache_exhausted", google)
        bridge.record("ad_cache_buffer_size_set", google)
        bridge.record("ad_impression", google)
        assertEquals(listOf("", "", "Pangle", "", "", ""), general.map { it.second["ad_source"] })
        assertEquals("", thinking.single { it.first == "ad_impression" }.second["ad_source"])
        assertEquals("Admob", host.single().adRevenueNetwork)
    }

    @Test fun onlyOneLoadTerminalCanCountTowardsFillGoals() {
        config["adfill_target_fpu"] = """[{"name":"filled","ad_types":["IV"],"fpu":1}]"""
        val request = fields("ignored") - "session_id" + ("request_id" to "one")
        repeat(2) { bridge.record("ad_loaded", request) }
        bridge.record("ad_load_fail", request)
        val other = request + ("request_id" to "two")
        bridge.record("ad_load_fail", other)
        bridge.record("ad_loaded", other)
        assertEquals(listOf("ad_loaded", "ad_load_fail"), general.map { it.first })
        assertEquals(listOf("filled"), goals)
        assertEquals(1, preferences.getInt("topon_interstitial_ad_total_load_suc", 0))
    }

    @Test fun clickProtectionAndImpressionUseTheSameIdWithoutRepeatingRevenue() {
        val data = fields("session")
        // 点击早于收益结算时也要保留同一标识，每次真实点击都应由保护逻辑统计。
        bridge.record("ad_click", data - "value")
        bridge.record("ad_impression", data)
        bridge.record("ad_click", data - "value")
        bridge.record("ad_close", data)
        val impression = thinking.single { it.first == "ad_impression" }.second
        assertEquals("session_unit", impression["ad_unique_id"])
        assertEquals(List(2) { impression["ad_unique_id"] }, clicks.map { it["ad_unique_id"] })
        assertEquals(1, host.size)
    }

    @Test fun interactionsBeforeSettlementKeepLegacyDefaultsButNeverSettle() {
        val early = fields("google") - "currency" - "value"
        bridge.record("ad_click", early + ("ad_platform" to "Admob"))
        bridge.record("ad_close", early + mapOf("session_id" to "pag", "ad_platform" to "Pangle"))
        assertEquals(listOf(0.0, 0.0), general.map { it.second["value"] })
        assertEquals(listOf("", "USD"), general.map { it.second["currency"] })
        assertTrue(host.isEmpty())
        bridge.record("ad_impression", fields("google") + ("ad_platform" to "Admob"))
        bridge.record("ad_close", early + ("ad_platform" to "Admob"))
        assertEquals(0.012345, general.last().second["value"])
        assertEquals(0.012345, host.single().revenue.value, 0.0)
    }

    @Test fun failedSessionsAndRepeatedTerminalEventsDoNotChangeRevenueOrCounters() {
        val failed = fields("failed")
        val paid = fields("paid")
        repeat(2) { bridge.record("ad_show_fail", failed) }
        bridge.record("ad_impression", failed)
        bridge.record("ad_impression", paid)
        bridge.record("ad_show_fail", paid)
        assertEquals(listOf("failed"), general.map { it.second["session_id"] })
        assertEquals(listOf("paid"), thinking.map { it.second["session_id"] })
        assertEquals(1, host.size)
        assertEquals(1, preferences.getInt("topon_interstitial_ad_total_shows", 0))
        assertEquals(1, preferences.getInt("topon_interstitial_ad_total_show_fails", 0))
    }

    @Test fun onlyConfirmedFormatLimitsRestoreTheLegacyFailureReason() {
        fun fail(id: String, limit: Blocker, reason: String) {
            trackAdRequest(AdPositions.EPISODE, AdFormat.INTERSTITIAL, setOf(limit)) {
                bridge.record("ad_position", fields(id))
            }
            bridge.record("ad_show_fail", fields(id) + ("reason" to reason))
        }
        fail("daily", Blocker.DAILY_CLICK_LIMIT, "frequency_capped")
        fail("cooldown", Blocker.MIN_INTERVAL, "frequency_capped")
        fail("empty", Blocker.DAILY_SHOW_LIMIT, "no_inventory")
        val failures = general.filter { it.first == "ad_show_fail" }.map { it.second }
        assertEquals(listOf("total_click_limit_exceeded", "frequency_capped", "no_inventory"), failures.map { it["reason"] })
        assertEquals(listOf("frequency_capped", null, null), failures.map { it["sdk_reason"] })
        assertTrue(host.isEmpty())
    }

    @Test fun capFallbackAndKnownInventoryFailuresKeepEntryAndOriginalSdkReason() {
        fun fail(id: String, format: String, sdkReason: String, bidFailure: String? = null) {
            val data = fields(id, format)
            val capped = if (id == "both" || id == "mismatch") setOf(Blocker.DAILY_CLICK_LIMIT) else emptySet()
            trackAdRequest(AdPositions.EPISODE, AdFormat.REWARDED, capped,
                activeFormat = AdFormat.INTERSTITIAL, bidFailure = bidFailure) {
                bridge.record("ad_position", data)
            }
            bridge.record("ad_show_fail", data + ("reason" to sdkReason))
        }
        fail("both", "Interstitial", "frequency_capped")
        fail("mismatch", "Rewarded", "frequency_capped")
        fail("none", "Interstitial", "no_inventory", "no_ad_available_after_load")
        fail("closed", "Interstitial", "slot_disabled", "no_ad_available_after_load")
        fail("unknown", "Interstitial", "no_inventory")
        val failures = general.filter { it.first == "ad_show_fail" }.map { it.second }
        assertTrue(failures.all { it["ad_format"] == "Rewarded" })
        assertEquals(listOf("total_click_limit_exceeded", "frequency_capped", "no_ad_available_after_load",
            "slot_disabled", "no_inventory"), failures.map { it["reason"] })
        assertEquals(listOf("frequency_capped", null, "no_inventory", null, null), failures.map { it["sdk_reason"] })
    }

    @Test fun synchronousFailureDoesNotLeaveTheNextRequestWithAnOldEntryFormat() {
        val position = AdPositions.APP_OPEN
        val rejected = runCatching {
            trackAdRequest(position, AdFormat.OPEN) { error("request rejected before ad_position") }
        }
        assertTrue(rejected.isFailure)
        val displayed = fields("new") + ("position" to position)
        trackAdRequest(position, AdFormat.INTERSTITIAL) { bridge.record("ad_position", displayed) }
        bridge.record("ad_impression", displayed)
        assertEquals("Interstitial", general.single().second["ad_format"])
        assertTrue(thinking.all { it.second["ad_format"] == "Interstitial" })
    }

    @Test fun bannerRefreshUsesIndividualSessionsAndPreservesCurrencyAndZero() {
        // 同一挂载的自动刷新按独立 session_id 结算，缺少来源时沿用旧版回退值。
        val initial = fields("initial", "Banner", 0.0) + mapOf(
            "banner_session_id" to "initial", "revenue_status" to "timeout_zero", "ad_source" to " ", "ad_platform" to "Admob",
        )
        bridge.record("ad_impression", initial)
        bridge.record("ad_impression", initial + mapOf(
            "session_id" to "next", "value" to 0.04, "currency" to "EUR", "revenue_status" to "reported",
        ))
        assertEquals(listOf("ad_impression", "ad_impression"), thinking.map { it.first })
        assertEquals(listOf(0.0, 0.04), host.map { it.revenue.value })
        assertEquals(listOf("USD", "EUR"), host.map { it.revenue.currencyCode })
        assertEquals("Admob", host.first().adRevenueNetwork)
        assertEquals("unit", host.first().adSourceId)
        assertEquals("", host.first().adRevenuePlacement)
    }

    @Test fun topOnUsesPlacementIdOnlyForBannerAndFullscreenNative() {
        // 只调整收益对象的旧有 placement 口径，数数仍需保留 SDK 的实际来源维度。
        val extra = mapOf("ad_source_placement" to "scenario")
        bridge.record("ad_impression", fields("banner", "Banner") + extra)
        bridge.record("ad_impression", fields("full", "Native") + extra)
        bridge.record("ad_impression", fields("inline", "Native") + extra + ("position" to AdPositions.MAIN_NATIVE))
        bridge.record("ad_impression", fields("google", "Banner") + extra + ("ad_platform" to "GAM"))
        assertEquals(listOf("unit", "unit", "scenario", "scenario"), host.map { it.adRevenuePlacement })
        assertTrue(thinking.filter { it.first == "ad_impression" }.all { it.second["ad_source_placement"] == "scenario" })
    }

    @Test fun inheritedCountersFollowEntryAndActualPlatformIndependently() {
        // 跨形态改道时，展示入口沿用开屏累计数，曝光及关闭按广告平台的实际形态累计。
        preferences.edit().putInt("ad_position_splash_show_triggers", 10)
            .putInt("topon_full_native_total_shows", 20).putInt("topon_full_native_total_close", 30)
            .putInt("app_open_ad_total_load_suc", 40).apply()
        val data = fields("redirect", "Native")
        trackAdRequest(AdPositions.EPISODE, AdFormat.OPEN) {
            bridge.record("ad_position", data - "ad_platform")
        }
        bridge.record("ad_impression", data)
        bridge.record("ad_close", data)
        bridge.record("ad_loaded", fields("load", "Splash") + ("ad_platform" to "Admob"))
        bridge.record("ad_show_fail", fields("none") - "ad_platform")
        assertEquals("Splash", general.first().second["ad_format"])
        assertEquals(listOf(11, 31, 41, null), general.map { it.second["number"] })
        val actualImpression = thinking.single { it.first == "ad_impression" }.second
        assertEquals(21, actualImpression["number"])
        assertEquals("Splash", actualImpression["ad_format"])
        assertEquals("FullNative", actualImpression["actual_ad_format"])
        assertEquals(11, preferences.getInt("ad_position_splash_show_triggers", 0))
        assertEquals(21, preferences.getInt("topon_full_native_total_shows", 0))
    }

    @Test fun overlappingRequestsAndOutOfOrderResultsPreserveRequestedAndActualFormats() {
        // 同位置的两次展示都选中插屏，第二次由激励改道。允许 ad_position 早于 show 返回。
        val position = AdPositions.EPISODE
        trackAdRequest(position, AdFormat.INTERSTITIAL) { Unit }
        trackAdRequest(position, AdFormat.REWARDED) {
            bridge.record("ad_position", fields("first"))
            bridge.record("ad_position", fields("second"))
        }
        bridge.record("ad_impression", fields("second"))
        bridge.record("ad_show_fail", fields("first"))
        bridge.record("ad_close", fields("second") - "value" - "currency")
        assertEquals(listOf("Interstitial", "Rewarded", "Interstitial", "Interstitial"), general.map { it.second["ad_format"] })
        assertEquals(0.012345, general.last().second["value"])
        thinking.forEach { (_, props) ->
            assertEquals("Rewarded", props["ad_format"])
            assertEquals("Interstitial", props["actual_ad_format"])
        }
        assertEquals("Interstitial", host.single().adFormat)
    }

    @Test fun mixedAuctionAttributesEntryAndFinalFallbackIndependentOfFirstWinner() {
        // ReMax 的 ad_position 可能先报首个赢家，也可能与入口一致。后续跨形态回退不再产生 ad_position。
        for ((index, format) in listOf("Splash", "Interstitial").withIndex()) {
            trackAdRequest(AdPositions.EPISODE, AdFormat.OPEN) {
                bridge.record("ad_position", fields("bid$index", format) - "ad_platform")
            }
        }
        bridge.record("ad_impression", fields("bid1", "Splash"))
        bridge.record("ad_impression", fields("bid0", "Interstitial"))
        bridge.record("ad_close", fields("bid0", "Interstitial"))
        assertEquals(listOf("Splash", "Splash", "Interstitial"), general.map { it.second["ad_format"] })
        assertTrue(thinking.all { it.second["ad_format"] == "Splash" })
        assertEquals(
            listOf("Splash", "Interstitial"),
            thinking.filter { it.first == "ad_impression" }.map { it.second["actual_ad_format"] },
        )
        assertEquals(listOf("Splash", "Interstitial"), host.map { it.adFormat })
    }

    @Test fun manualFullscreenNativeCloseBeforeSettlementIsReportedOnce() {
        // 先点关闭，数数曝光、用户关闭和迟到的平台关闭共用一次会话。
        val data = fields("native", "Native") + mapOf("ad_platform" to "GAM", "Is_Preloading" to true)
        trackAdRequest(AdPositions.EPISODE, AdFormat.NATIVE) { bridge.record("ad_position", data) }
        assertEquals("FullNative", general.single().second["ad_format"])
        assertNull(history.manualClose("native"))
        bridge.record("ad_impression", data)
        bridge.record("ad_close", data)
        assertNull(history.manualClose("native"))
        assertEquals("FullNative", host.single().adFormat)
        assertEquals(listOf("ad_position", "ad_close"), general.map { it.first })
        assertEquals("FullNative", general.last().second["ad_format"])
        assertEquals(true, general.last().second["Is_Preloading"])
        assertEquals(0.012345, general.last().second["value"])
    }

    @Test fun rewardedCloseUsesOnlyTheRewardKnownAtCloseForItsOwnSession() {
        val first = fields("first", "Rewarded")
        val second = fields("second", "Rewarded")
        bridge.record("ad_reward_earned", first + ("reward_amount" to 1))
        bridge.record("ad_close", second)
        bridge.record("ad_reward_earned", second)
        bridge.record("ad_close", first)
        bridge.record("ad_close", fields("other"))
        assertEquals(listOf("", "true", null), general.filter { it.first == "ad_close" }.map { it.second["isended"] })
        assertTrue(host.isEmpty())
    }

    @Test fun readyInventoryIsIndependentOfTheGooglePreloadingFlag() {
        bridge.record("ad_impression", fields("regular") + mapOf("request_id" to "r", "Is_Preloading" to false))
        bridge.record("ad_impression", fields("pool") + mapOf("pool_id" to "p", "Is_Preloading" to true))
        bridge.record("ad_impression", fields("refresh", "Banner") + ("show_trigger" to "platform_refresh"))
        bridge.record("ad_show_fail", fields("empty") - "ad_platform")
        val impressions = thinking.filter { it.first == "ad_impression" }.map { it.second }
        assertEquals(listOf(true, true, false), impressions.map { it["is_preload"] })
        assertEquals(listOf(false, true, null), impressions.map { it["Is_Preloading"] })
        assertEquals(false, general.single().second["is_preload"])
    }

    @Test fun targetingResultComparesTheActualSdkSnapshotAndDoesNotReplaceValidCacheOnFailure() {
        val key = "admob_content_targeting_last_valid_config"
        preferences.edit().putString(key, "{}").apply()
        fun checkResult(raw: String?, applied: String?, result: String, error: String = "") {
            assertEquals(
                mapOf("result" to result, "error_code" to error),
                targetingFetchFields(preferences, raw, applied),
            )
        }
        checkResult(null, "{}", "failed", "config_read_failed")
        checkResult("{", "{}", "failed", "invalid_config")
        checkResult(" {} ", "{}", "not_modified")
        checkResult("", null, "success")
        checkResult("", null, "not_modified")
        assertEquals("", preferences.getString(key, null))
    }

    @Test fun invalidTargetUpdateKeepsTheLastValidTargetsUntilExplicitlyCleared() {
        config["adfill_target_fpu"] = """[{"name":"fill","fpu":1,"ad_types":["IV"]}]"""
        bridge.record("ad_loaded", fields("load1"))
        config["adfill_target_fpu"] = "{"
        bridge.record("ad_loaded", fields("load2"))
        config["adfill_target_fpu"] = """[{"name":"fill","fpu":"bad","ad_types":["IV"]}]"""
        bridge.record("ad_loaded", fields("load3"))
        config["adfill_target_fpu"] = "[] trailing"
        bridge.record("ad_loaded", fields("corrupt"))
        config["adfill_target_fpu"] = "[]"
        bridge.record("ad_loaded", fields("load4"))
        assertEquals(listOf("fill", "fill", "fill", "fill"), goals)
    }

    @Test fun zeroFallbackCanCountTowardExposureButLateRevenueOnlyGoesToReconciliation() {
        config["AD_Count2"] = """[{"name":"seen","ipu":1,"ecpm":0,"ad_types":["NA"]}]"""
        config["adtarget_total_revenue"] = """[{"name":"earned","revenue":0.001,"ad_types":["NA"]}]"""
        val fallback = fields("inline", "Native", 0.0) + mapOf(
            "position" to AdPositions.PLAYER_NATIVE, "revenue_status" to "timeout_zero",
        )
        bridge.record("ad_impression", fallback)
        bridge.record("ad_revenue_adjusted", fallback + mapOf("previous_value" to 0.0, "value" to 0.012))
        assertEquals(listOf("ad_impression", "ad_revenue_adjusted"), thinking.map { it.first })
        assertTrue(general.isEmpty())
        assertEquals(listOf("seen"), goals)
        assertEquals(0.0, host.single().revenue.value, 0.0)
    }

    @Test fun aBrokenReporterDoesNotDropOrRepeatTheOtherSettlements() {
        val paid = mutableListOf<RevenueAdData>()
        val sink = RemaxAdEvents(
            targets, { host += it },
            reportByName = { _, _, _ -> error("report unavailable") },
            reportRevenue = { paid += it },
            history = history,
        )
        repeat(2) { sink.record("ad_impression", fields("a")) }
        sink.record("ad_revenue_adjusted", fields("a", value = 0.5))
        assertEquals(host.single(), paid.single())
    }

    @Test fun inheritedTargetsRespectStrictEcpmResetAndSingleTriggerFlags() {
        config["AD_Count2"] = """[{"name":"ipu","ipu":2,"ad_types":["IV"],"reset_after_trigger":false}]"""
        config["adfill_target_fpu"] = """[{"name":"fill","fpu":1,"ad_types":["iv"]}]"""
        config["adtarget_total_revenue"] = """[{"name":"total","revenue":0.1,"ad_types":["IV"]}]"""
        // 模拟升级前剩一次曝光、差 0.008 美元达标。默认 eCPM 门槛 8，恰好相等不计 IPU。
        preferences.edit().putLong("AD_Count2:ipu:count", 1)
            .putLong("adtarget_total_revenue:total:micros", 92_000).apply()
        bridge.record("ad_loaded", fields("load1"))
        bridge.record("ad_loaded", fields("load2"))
        bridge.record("ad_impression", fields("a", value = 0.008))
        assertEquals(listOf("fill", "fill", "total"), goals)
        assertEquals(0L, preferences.getLong("adtarget_total_revenue:total:micros", -1))
        bridge.record("ad_impression", fields("b"))
        bridge.record("ad_impression", fields("c"))
        bridge.record("ad_impression", fields("d") + ("currency" to "EUR"))
        assertEquals(listOf("fill", "fill", "total", "ipu"), goals)
        assertTrue(preferences.getBoolean("AD_Count2:ipu:triggered", false))
        assertEquals(24_690L, preferences.getLong("adtarget_total_revenue:total:micros", -1))
    }

    @Test fun invalidMoneyNeverReachesLedgerAndBadTargetsDoNotBlockOtherChannels() {
        config["AD_Count2"] = "bad"
        config["adfill_target_fpu"] = """[{"name":"bad","fpu":-1,"ad_types":["IV"]}]"""
        bridge.record("ad_loaded", fields("load"))
        listOf(-1.0, Double.POSITIVE_INFINITY, Double.NaN).forEachIndexed { index, value ->
            bridge.record("ad_impression", fields("bad$index", value = value))
        }
        bridge.record("ad_impression", fields("empty") - "currency")
        bridge.record("ad_impression", fields("ok"))
        assertTrue(goals.isEmpty())
        assertEquals(0.012345, host.single().revenue.value, 0.0)
    }

    @Test fun watchTaskKeepsActionWhenEventsArriveAfterTheSubmittingCoroutine() = runTest {
        val position = AdPositions.WATCH_ADS_EARN
        val attempt = AdDisplayAttempt(position, "watch-action")
        val event = fields("watch-session") + ("position" to position)
        val diagnostics = RemaxInventoryEvents(bridge, this)
        AdDisplayTracking.track(attempt) {
            trackAdRequest(position, AdFormat.INTERSTITIAL) { ShowResult.Submitted("watch-session") }
        }
        // EventSink 和平台确认可能晚于提交。已释放的败选广告不能确认任务曝光。
        val signal = event + ("callback" to "impression")
        diagnostics.record("platform_callback", signal + mapOf("disposed" to true, "ad_unit_name" to "loser"))
        assertNull(attempt.impressionSessionId)
        diagnostics.record("platform_callback", signal + ("disposed" to false))
        assertEquals("watch-session", attempt.impressionSessionId)
        bridge.record("ad_position", event)
        bridge.record("ad_impression", event)
        yield()
        assertEquals("watch-action", general.single().second["action_id"])
        assertEquals(1, thinking.count { it.first == "ad_sdk_impression" })
        assertEquals(1, host.size)
    }

    @Test fun mmupClicksUseActualWinnerAndCurrentSourceWithoutRepeatingAnySettlement() {
        val data = fields("mmup") + mapOf(
            "ad_source" to "network", "ad_source_id" to "source", "ad_source_placement" to "scenario",
        )
        val click = fields("mmup") - "currency" - "value"
        trackAdRequest(AdPositions.EPISODE, AdFormat.REWARDED) { bridge.record("ad_position", click) }
        bridge.record("ad_click", click)
        bridge.record("ad_impression", data)
        bridge.record("ad_click", click)
        bridge.record("ad_revenue_adjusted", data + mapOf("value" to 0.02, "ad_source_id" to "corrected"))
        bridge.record("ad_click", click)
        bridge.record("ad_impression", data)
        assertEquals(listOf(0.0, 0.012345, 0.02), externalClicks.map { it.revenue.value })
        assertEquals(listOf("unit", "source", "corrected"), externalClicks.map { it.adSourceId })
        assertEquals(listOf("TopOn", "network", "network"), externalClicks.map { it.adRevenueNetwork })
        assertTrue(externalClicks.all { it.adFormat == "Interstitial" })
        assertEquals(host.single(), externalClicks[1])
        assertEquals("Rewarded", thinking.first().second["ad_format"])
        assertEquals(3, clicks.size)
    }

    @Test fun regularGoogleLoadsKeepLegacySecondsAlongsideNewFailureDetails() {
        val values = mapOf(
            "ad_platform" to "GAM", "ad_format" to "Interstitial", "request_id" to "regular-google",
        )
        bridge.record("ad_start_load", values)
        bridge.record("ad_load_fail", values + mapOf(
            "latency_ms" to 1001L, "reason" to "network_error", "sdk_error_code" to "2",
        ))
        assertTrue(general.all { it.second["Is_Preloading"] == false && it.second["ad_buff_size"] == 1 })
        val failure = general.last().second
        assertEquals(2, failure["pass_time"])
        assertEquals(1001L, failure["latency_ms"])
        assertEquals("network_error", failure["reason"])
        assertEquals("2", failure["sdk_error_code"])
        bridge.record("ad_loaded", mapOf("ad_platform" to "Pangle", "latency_ms" to 0))
        assertEquals(0, general.last().second["pass_time"])
        assertNull(general.last().second["Is_Preloading"])
    }

    @Test fun missingSessionCannotSettleUntraceableRevenue() {
        bridge.record("ad_impression", fields("unidentified") - "session_id")
        bridge.record("ad_impression", fields("  "))
        assertTrue(host.isEmpty())
    }
}
