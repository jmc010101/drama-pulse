package com.kineticafeel.shortdrama.ad

import android.os.SystemClock
import com.remax.ads.AdBid
import com.remax.ads.AdFormat
import com.remax.ads.AdSlot
import com.remax.ads.AdUnit
import com.remax.ads.FrequencyStatus.Blocker
import com.remax.ads.InventoryStatus
import com.remax.ads.Platform
import com.remax.ads.ReMax
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger
import net.corekit.core.report.ReportDataManager
import java.util.Locale
import java.util.UUID

/** 竞价发生在主线程，统计 SDK 的等待和投递在后台串行执行，避免影响比价窗口。 */
private val bidReportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

private fun reportBidEvent(name: String, fields: Map<String, Any>) {
    bidReportScope.launch {
        try {
            if (name == "bidding") ReportDataManager.reportDataByName("ThinkingData", name, fields)
            else ReportDataManager.reportData(name, fields)
        } catch (error: Exception) {
            CoreLogger.w("ReMax: 竞价事件投递失败 $name", error)
        }
    }
}

internal fun dailyLimitReason(blockers: Set<Blocker>): String? = when {
    Blocker.DAILY_SHOW_LIMIT in blockers -> "total_show_limit_exceeded"
    Blocker.DAILY_CLICK_LIMIT in blockers -> "total_click_limit_exceeded"
    else -> null
}

/** 沿用 Bill 的总控检查顺序。此时尚未进入竞价，没有 bid_id、平台或平台排除事件。 */
internal fun startEligibleBidRound(
    position: String,
    format: AdFormat,
    totalBlockers: Set<Blocker>,
    report: (String, Map<String, Any>) -> Unit,
    start: () -> RemaxBidEvents?,
): RemaxBidEvents? {
    val reason = dailyLimitReason(totalBlockers) ?: return start()
    report("ad_bid_fail", mapOf("ad_format" to analyticsAdFormat(format.wire, position), "reason" to reason))
    return null
}

/** 在实际竞价前检查形态总控。通过后，开发工具固定来源时仍跳过平台竞价。 */
internal fun ReMax.startBidEvents(position: String, format: AdFormat, slot: AdSlot): RemaxBidEvents? = try {
    val frequency = frequencyStatus(format)
    startEligibleBidRound(position, format, frequency.total.blockers, ::reportBidEvent) {
        if (RemaxAds.isFixedSource) return@startEligibleBidRound null
        RemaxBidEvents(
            position, format, resolveUnits(position, format), frequency.eligiblePlatforms,
            slot::inventoryStatus, SystemClock::elapsedRealtime, frequency.platforms.mapValues { it.value.limits.blockers },
            ::reportBidEvent,
        )
    }
} catch (error: Exception) {
    CoreLogger.w("ReMax: 获取竞价统计快照失败", error)
    null
}

/**
 * 一种广告形态对应一轮竞价。只读库存和调用方已取得的降序报价，不取走素材，也不触发收益。
 * 旧版按平台统计无缓存，同一平台多个广告单元都确定为空时才报一次。
 */
internal class RemaxBidEvents(
    private val position: String,
    private val format: AdFormat,
    units: List<AdUnit>,
    eligiblePlatforms: List<Platform>,
    private val inventory: () -> InventoryStatus,
    private val elapsedMillis: () -> Long,
    blockers: Map<Platform, Set<Blocker>>,
    private val report: (String, Map<String, Any>) -> Unit,
) {
    private val platforms = units.filter { it.format == format && it.platform in eligiblePlatforms }
        .groupBy { it.platform }
    private val common = mapOf(
        "bid_id" to UUID.randomUUID().toString(),
        "ad_format" to analyticsAdFormat(format.wire, position),
        "position" to position,
    )
    private val started = elapsedMillis()
    private data class Cutoff(val durationMillis: Long, val empty: Set<Platform>, val cutShort: Set<Platform>)

    private var cutoff: Cutoff? = null
    private var finished = false

    init {
        // 只报当前广告位原本可用的平台。形态总控和展示预留不误记为平台当天次数超限。
        for (platform in units.filter { it.format == format }.map { it.platform }.distinct() - platforms.keys) {
            val limits = blockers[platform].orEmpty()
            val reason = when {
                Blocker.DAILY_SHOW_LIMIT in limits -> "show_limit_exceeded"
                Blocker.DAILY_CLICK_LIMIT in limits -> "click_limit_exceeded"
                Blocker.MIN_INTERVAL in limits -> "interval_not_met"
                else -> continue
            }
            emit("ad_bid_excluded", "ad_platform" to platform.wire, "exclusion_type" to "frequency_limit", "reason" to reason)
        }
        emit("ad_bid_start", "platforms" to platforms.keys.sorted().joinToString(",") { it.wire })
        for (platform in emptyPlatforms()) {
            emit("ad_no_cache", "ad_platform" to platform.wire, "ad_unit_name" to platforms.getValue(platform).first().id)
        }
    }

    /** 同一平台的普通缓存和官方池都能确认无货时才算空；未返回或无法核验的库存不猜测。 */
    private fun emptyPlatforms(): Set<Platform> {
        if (platforms.isEmpty()) return emptySet()
        val state = runCatching { inventory().units.associateBy { it.unit } }.getOrNull() ?: return emptySet()
        return platforms.filterValues { units ->
            units.all { unit ->
                val status = state[unit]
                status?.regularReadyCount == 0 && (status.poolAvailability == InventoryStatus.PoolAvailability.ABSENT ||
                    status.poolAvailability == InventoryStatus.PoolAvailability.NOT_READY)
            }
        }.keys
    }

    /** 在倒计时和等待宿主恢复之前冻结耗时。跨形态竞价只截断当前形态尚未完成的平台。 */
    fun closeWindow(pending: Set<AdUnit> = emptySet()) {
        if (cutoff != null) return
        val duration = (elapsedMillis() - started).coerceAtLeast(0L)
        val empty = emptyPlatforms()
        val cutShort = empty.filterTo(mutableSetOf()) { platform -> platforms.getValue(platform).any(pending::contains) }
        cutoff = Cutoff(duration, empty, cutShort)
    }

    /** 用实际报价复核胜者。只将旧版 BiddingFailureReason 接受的两种明确失败交给展示埋点。 */
    fun finish(bids: List<AdBid>): String? {
        if (finished) return null
        finished = true
        closeWindow()
        val end = checkNotNull(cutoff)
        val candidates = bids.filter { it.position == position && it.format == format }
        val winner = candidates.firstOrNull()
        for (platform in end.empty) {
            // 迟到的实际胜者不能同时记为失败。其他平台按截止时已返回或仍在途分别统计。
            if (platform == winner?.platform) continue
            val reason = if (platform in end.cutShort) "comparison_window_closed" else "no_cache_after_load"
            emit("ad_bid_fail", "ad_platform" to platform.wire, "reason" to reason)
        }
        if (platforms.isNotEmpty()) emit("bidding", "log" to bidLog(candidates))
        if (winner == null) {
            val reason = when {
                platforms.isEmpty() -> "no_platform_available_after_exclusion"
                end.cutShort.isNotEmpty() -> "comparison_window_closed"
                end.empty.size == platforms.size -> "no_ad_available_after_load"
                else -> return null
            }
            emit("ad_bid_fail", "reason" to reason)
            return reason.takeUnless { it == "comparison_window_closed" }
        }
        emit(
            "ad_bid_win",
            "ad_platform" to winner.platform.wire,
            "duration_ms" to end.durationMillis,
            "cpm" to pricePerImpression(winner),
        )
        return null
    }

    /** 旧版 cpm 和竞价详情都是单次美元报价，缺价按 0。只有展示前的 USD eCPM 需要除千。 */
    private fun pricePerImpression(bid: AdBid?) = String.format(Locale.US, "%.8f", (bid?.price ?: 0.0) / 1_000.0)

    private fun bidLog(candidates: List<AdBid>): String {
        val label = when (format) {
            AdFormat.OPEN -> "开屏"
            AdFormat.INTERSTITIAL -> "插页"
            AdFormat.REWARDED -> "激励"
            AdFormat.NATIVE -> if (isFullscreenNativePosition(position)) "全屏原生" else "原生"
            AdFormat.BANNER -> "Banner"
        }
        val sources = listOf(Platform.ADMOB, Platform.GAM, Platform.PANGLE, Platform.TOPON)
        return sources.joinToString(", ", prefix = "${label}竞价结果 -> ") { source ->
            val price = pricePerImpression(candidates.firstOrNull { it.platform == source })
            val name = if (source == Platform.ADMOB) "AdMob" else source.wire
            "$name: $price 美元" + if (source in platforms) "" else "(禁用)"
        }
    }

    /** 上报异常不改变广告的候选排序或展示结果。 */
    private fun emit(name: String, vararg fields: Pair<String, Any>) {
        try {
            report(name, if (name == "bidding") fields.toMap() else common + fields)
        } catch (error: Exception) {
            CoreLogger.w("ReMax: $name 投递失败", error)
        }
    }
}
