package com.kineticafeel.shortdrama.ad

import com.remax.ads.AdBid
import com.remax.ads.AdFormat
import com.remax.ads.AdPriceQuote
import com.remax.ads.AdUnit
import com.remax.ads.FrequencyStatus.Blocker
import com.remax.ads.InventoryStatus
import com.remax.ads.Platform
import com.remax.ads.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 使用 SDK 公开库存快照和真实 AdBid 类型，验证竞价口径，不向统计平台发送测试数据。 */
class RemaxBidEventsTest {
    private val open = AdUnit(Platform.ADMOB, AdFormat.OPEN, "open")
    private val first = AdUnit(Platform.ADMOB, AdFormat.INTERSTITIAL, "first")
    private val second = first.copy(id = "second")
    private val topOn = AdUnit(Platform.TOPON, AdFormat.INTERSTITIAL, "topon")
    private val events = mutableListOf<Pair<String, Map<String, Any>>>()
    private val logs = mutableListOf<Map<String, Any>>()
    private var elapsed = 20L
    private var inventory = emptyList<InventoryStatus.UnitStatus>()

    private fun bid(unit: AdUnit, price: Double?, position: String = AdPositions.APP_OPEN) =
        AdBid(Slot(unit.format, position), unit, AdPriceQuote(price))

    /** 允许在竞价过程中独立更新快照，覆盖等待前后的库存与计时差异。 */
    private fun start(
        format: AdFormat,
        units: List<AdUnit>,
        eligible: List<Platform> = Platform.entries,
        blockers: Map<Platform, Set<Blocker>> = emptyMap(),
    ) =
        RemaxBidEvents(
            AdPositions.APP_OPEN, format, units, eligible,
            { InventoryStatus(InventoryStatus.Availability.UNKNOWN, inventory, 0) },
            { elapsed }, blockers,
        ) { name, fields ->
            if (name == "bidding") logs += fields else events += name to fields
        }

    @Test fun crossFormatBidsRetainSeparateWinnersAndEachRoundEndsOnce() {
        val splash = start(AdFormat.OPEN, listOf(open))
        val interstitial = start(AdFormat.INTERSTITIAL, listOf(first, second, topOn))
        // 即使插屏最终胜出，开屏形态仍有本轮自己的有效赢家。其他位置的报价不能混入。
        val bids = listOf(bid(first, 90.0, AdPositions.REWARD), bid(topOn, 12.34567), bid(open, 7.0), bid(second, 5.0))
        elapsed += 311
        splash.finish(bids)
        interstitial.finish(bids)
        interstitial.finish(emptyList())
        assertEquals(listOf("ad_bid_start", "ad_bid_start", "ad_bid_win", "ad_bid_win"), events.map { it.first })
        val payloads = events.map { it.second }
        assertEquals("Admob,TopOn", payloads[1]["platforms"])
        assertEquals(2, payloads.map { it["bid_id"] }.distinct().size)
        assertEquals(payloads[0]["bid_id"], payloads[2]["bid_id"])
        assertEquals(payloads[1]["bid_id"], payloads[3]["bid_id"])
        assertEquals("Splash", payloads[2]["ad_format"])
        assertEquals("TopOn", payloads[3]["ad_platform"])
        assertEquals(311L, payloads[3]["duration_ms"])
        assertEquals("0.01234567", payloads[3]["cpm"])
        assertTrue(payloads.all { it["position"] == AdPositions.APP_OPEN && "value" !in it })
        assertEquals(2, logs.size)
        assertEquals(setOf("log"), logs.last().keys)
        assertEquals(
            "插页竞价结果 -> AdMob: 0.00500000 美元, GAM: 0.00000000 美元(禁用), Pangle: 0.00000000 美元(禁用), TopOn: 0.01234567 美元",
            logs.last().getValue("log"),
        )
    }

    @Test fun totalLimitsOnlyReportOneFailureBeforeStartingAnyPlatformAuction() {
        val show = Blocker.DAILY_SHOW_LIMIT
        val click = Blocker.DAILY_CLICK_LIMIT
        for ((limits, reason) in listOf(
            setOf(show) to "total_show_limit_exceeded",
            setOf(click) to "total_click_limit_exceeded",
            setOf(click, show) to "total_show_limit_exceeded",
        )) {
            events.clear()
            val round = startEligibleBidRound(
                AdPositions.APP_OPEN, AdFormat.OPEN, limits, { name, fields -> events += name to fields },
            ) { error("Blocked formats must not start a bid") }
            assertNull(round)
            assertEquals(
                listOf("ad_bid_fail" to mapOf("ad_format" to "Splash", "reason" to reason)),
                events,
            )
        }
    }

    @Test fun totalIntervalAndReservationAreNotDailyLimitFailures() {
        val round = startEligibleBidRound(
            AdPositions.APP_OPEN, AdFormat.OPEN, setOf(Blocker.MIN_INTERVAL, Blocker.SHOW_RESERVATION),
            { name, fields -> events += name to fields },
        ) { start(AdFormat.OPEN, listOf(open)) }
        requireNotNull(round).finish(listOf(bid(open, 1.0)))
        assertEquals(listOf("ad_bid_start", "ad_bid_win"), events.map { it.first })
    }

    @Test fun knownPlatformLimitsAreReportedOncePerPlatformWithTheOriginalPriority() {
        val blockers = mapOf(
            Platform.ADMOB to setOf(Blocker.DAILY_CLICK_LIMIT, Blocker.DAILY_SHOW_LIMIT),
            Platform.TOPON to setOf(Blocker.MIN_INTERVAL),
            Platform.GAM to setOf(Blocker.DAILY_CLICK_LIMIT),
        )
        start(AdFormat.INTERSTITIAL, listOf(first, second, topOn), emptyList(), blockers).finish(emptyList())
        val excluded = events.filter { it.first == "ad_bid_excluded" }.map { it.second }
        assertEquals(listOf("Admob", "TopOn"), excluded.map { it["ad_platform"] })
        assertEquals(listOf("show_limit_exceeded", "interval_not_met"), excluded.map { it["reason"] })
        assertTrue(excluded.all { it["exclusion_type"] == "frequency_limit" })
        assertTrue(logs.isEmpty())
    }

    @Test fun missingCacheRequiresEveryUnitToBeKnownEmptyAndEligible() {
        val absent = InventoryStatus.PoolAvailability.ABSENT
        inventory = listOf(
            InventoryStatus.UnitStatus(first, 0, absent),
            InventoryStatus.UnitStatus(second, 0, InventoryStatus.PoolAvailability.READY),
            InventoryStatus.UnitStatus(topOn, 0, absent),
        )
        val round = start(AdFormat.INTERSTITIAL, listOf(first, second, topOn), listOf(Platform.ADMOB))
        // 同平台第二个 ID 的池已就绪，TopOn 不在准入列表。缺价有库存可获胜，报价保持旧版零值。
        round.finish(listOf(bid(second, null)))
        assertEquals(listOf("ad_bid_start", "ad_bid_win"), events.map { it.first })
        assertEquals("Admob", events.first().second["platforms"])
        assertEquals("0.00000000", events.last().second["cpm"])
    }

    @Test fun losingFormatDistinguishesUnfinishedPlatformsFromReturnedNoFill() {
        val absent = InventoryStatus.PoolAvailability.ABSENT
        inventory = listOf(
            InventoryStatus.UnitStatus(first, 0, absent),
            InventoryStatus.UnitStatus(topOn, 0, absent),
        )
        val round = start(AdFormat.INTERSTITIAL, listOf(first, topOn))
        round.closeWindow(setOf(open, topOn))
        round.finish(listOf(bid(open, 2.0)))
        val failures = events.filter { it.first == "ad_bid_fail" }.map { it.second }
        assertEquals(listOf("Admob", "TopOn", null), failures.map { it["ad_platform"] })
        assertEquals(
            listOf("no_cache_after_load", "comparison_window_closed", "comparison_window_closed"),
            failures.map { it["reason"] },
        )
    }

    @Test fun nativeLoadDeadlineKeepsOrdinaryCacheFailureReason() {
        val full = AdUnit(Platform.TOPON, AdFormat.NATIVE, "full")
        inventory = listOf(InventoryStatus.UnitStatus(full, 0, InventoryStatus.PoolAvailability.ABSENT))
        assertEquals("no_ad_available_after_load", start(AdFormat.NATIVE, listOf(full)).finish(emptyList()))
        assertEquals(listOf("ad_bid_start", "ad_no_cache", "ad_bid_fail", "ad_bid_fail"), events.map { it.first })
        assertEquals("full", events[1].second["ad_unit_name"])
        assertTrue(events.all { it.second["ad_format"] == "FullNative" })
        assertEquals("no_cache_after_load", events[2].second["reason"])
        assertEquals("no_ad_available_after_load", events[3].second["reason"])
    }

    @Test fun unknownCountsNeverBecomeNoFillAndEmptyParticipationIsExplicit() {
        inventory = listOf(InventoryStatus.UnitStatus(first, null, InventoryStatus.PoolAvailability.UNKNOWN))
        start(AdFormat.INTERSTITIAL, listOf(first)).finish(emptyList())
        assertEquals(listOf("ad_bid_start"), events.map { it.first })
        events.clear()
        assertEquals("no_platform_available_after_exclusion",
            start(AdFormat.INTERSTITIAL, listOf(first), emptyList()).finish(emptyList()))
        assertEquals(listOf("ad_bid_start", "ad_bid_fail"), events.map { it.first })
        assertEquals("no_platform_available_after_exclusion", events.last().second["reason"])
    }

    @Test fun cachedWinnerStillReportsEachEmptyPlatformOnce() {
        val absent = InventoryStatus.PoolAvailability.ABSENT
        for (format in listOf(AdFormat.INTERSTITIAL, AdFormat.NATIVE)) {
            events.clear()
            val cached = topOn.copy(format = format)
            val a = first.copy(format = format)
            val b = second.copy(format = format)
            inventory = listOf(
                InventoryStatus.UnitStatus(cached, 1, absent),
                InventoryStatus.UnitStatus(a, 0, absent),
                InventoryStatus.UnitStatus(b, 0, absent),
            )
            val round = start(format, listOf(cached, a, b))
            round.closeWindow(setOf(open))
            round.finish(listOf(bid(cached, 3.0)))
            assertEquals(listOf("ad_bid_start", "ad_no_cache", "ad_bid_fail", "ad_bid_win"), events.map { it.first })
            assertEquals("Admob", events[2].second["ad_platform"])
            assertEquals("no_cache_after_load", events[2].second["reason"])
        }
    }

    @Test fun winningRoundReportsSlowPlatformAndExcludesCountdownFromDuration() {
        val absent = InventoryStatus.PoolAvailability.ABSENT
        inventory = listOf(InventoryStatus.UnitStatus(first, 0, absent), InventoryStatus.UnitStatus(topOn, 0, absent))
        val round = start(AdFormat.INTERSTITIAL, listOf(first, topOn))
        inventory = listOf(InventoryStatus.UnitStatus(first, 1, absent), InventoryStatus.UnitStatus(topOn, 0, absent))
        elapsed += 600
        round.closeWindow(setOf(topOn))
        elapsed += 2_000
        round.finish(listOf(bid(first, 3.0)))
        val failure = events.single { it.first == "ad_bid_fail" }.second
        assertEquals("TopOn", failure["ad_platform"])
        assertEquals("comparison_window_closed", failure["reason"])
        assertEquals(600L, events.last().second["duration_ms"])
    }

    @Test fun higherPriceDuringCountdownCanWinWithoutAlsoBeingMarkedFailed() {
        val absent = InventoryStatus.PoolAvailability.ABSENT
        inventory = listOf(InventoryStatus.UnitStatus(first, 1, absent), InventoryStatus.UnitStatus(topOn, 0, absent))
        val round = start(AdFormat.INTERSTITIAL, listOf(first, topOn))
        elapsed += 600
        round.closeWindow(setOf(topOn))
        elapsed += 2_000
        round.finish(listOf(bid(topOn, 6.0), bid(first, 3.0)))
        assertEquals(listOf("ad_bid_start", "ad_no_cache", "ad_bid_win"), events.map { it.first })
        assertEquals("TopOn", events.last().second["ad_platform"])
        assertEquals(600L, events.last().second["duration_ms"])
    }
}
