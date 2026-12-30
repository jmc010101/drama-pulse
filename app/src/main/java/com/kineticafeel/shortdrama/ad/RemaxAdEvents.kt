package com.kineticafeel.shortdrama.ad

import android.app.Application
import android.content.SharedPreferences
import com.remax.ads.AdErrorReason
import com.remax.ads.AdFormat
import com.remax.ads.Event
import com.remax.ads.EventSink
import com.remax.ads.Placement
import com.remax.ads.Platform
import com.remax.ads.ShowResult
import com.remax.ads.FrequencyStatus.Blocker
import com.remax.config.remote.RemoteConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.corekit.core.ads.RevenueAdData
import net.corekit.core.ads.RevenueAdManager
import net.corekit.core.ads.RevenueInfo
import net.corekit.core.ext.kv
import net.corekit.core.log.CoreLogger
import net.corekit.core.report.ReportDataManager
import net.corekit.metrics.data.AdDisplayAttempt
import net.corekit.metrics.data.AdDisplayTracking
import java.util.UUID
import kotlin.math.ceil

/** 与 SDK 事件队列同样有界，避免极端情况下丢失终态导致会话常驻。 */
private const val MAX_SESSIONS = 2_048
private const val FULL_NATIVE = "FullNative"

internal fun analyticsAdFormat(format: String, position: String): String =
    if (format == AdFormat.NATIVE.wire && isFullscreenNativePosition(position)) FULL_NATIVE else format

/** 改道时保留原请求格式。相同广告位的提交按主线程调用顺序与后台 ad_position 配对。 */
private class AdRequest(
    val position: String,
    val entry: String,
    val active: String,
    val limitReason: String?,
    val bidFailure: String?,
    val attempt: AdDisplayAttempt? = AdDisplayTracking.capture(position),
)
private val requests = ArrayDeque<AdRequest>()
private val interactions = AdInteractions()

private val hostEventScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

/** 已开始等待库存但未执行 show 的取消请求不会有 SDK 会话。独立补齐旧版请求与失败，不占用展示归因队列。 */
internal fun reportAbortedAdRequest(position: String, format: AdFormat, reason: String) {
    val attempt = AdDisplayTracking.capture(position)
    hostEventScope.launch {
        val type = analyticsAdFormat(format.wire, position)
        val fields = mapOf("position" to position, "ad_format" to type, "session_id" to UUID.randomUUID().toString())
        try {
            val positionFields = AdDisplayTracking.bindPosition(attempt, fields)
            ReportDataManager.reportData(Event.POSITION.wire, withNumber(kv, Event.POSITION.wire, positionFields, type))
            ReportDataManager.reportData(Event.SHOW_FAIL.wire, fields + mapOf("reason" to reason, "is_preload" to false))
        } catch (error: Exception) {
            CoreLogger.w("ReMax: 准备阶段的取消事件投递失败", error)
        }
    }
}

/** 旧版仅在首轮在线配置读取后上报一次。直接比对 SDK 选用的 JSON，不单独拉取或解析定向规则。 */
internal fun reportTargetingFetch(settings: RemoteConfig, succeeded: Boolean) {
    try {
        val key = "admob_content_targeting_config"
        val raw = if (succeeded) runCatching { settings.readValue(key).orEmpty() }.getOrNull() else null
        val fields = targetingFetchFields(kv, raw, settings.snapshot.value.rawJson(key))
        ReportDataManager.reportData("ad_targeting_config_fetch", fields)
    } catch (error: Exception) {
        CoreLogger.w("ReMax 定向配置结果投递失败", error)
    }
}

internal fun targetingFetchFields(
    store: SharedPreferences,
    raw: String?,
    applied: String?,
): Map<String, String> {
    if (raw == null) return mapOf("result" to "failed", "error_code" to "config_read_failed")
    if (raw.trim() != applied.orEmpty().trim()) return mapOf("result" to "failed", "error_code" to "invalid_config")
    val cacheKey = "admob_content_targeting_last_valid_config"
    val same = store.getString(cacheKey, null)?.trim() == raw.trim()
    if (!same) store.edit().putString(cacheKey, raw).apply()
    return mapOf("result" to if (same) "not_modified" else "success", "error_code" to "")
}

/** 兼容旧版 AdPositionTracker 和各平台 Controller 在 Core 默认存储中维护的独立计数键。 */
private fun counterKey(name: String, format: String, platform: String?): String? {
    // ad_position 按入口形态累计，跨位置和平台共享，名称与平台统计中的前缀不同。
    val type = when (format) {
        "Splash" -> "splash"
        "Interstitial" -> "interstitial"
        "Rewarded" -> "rewarded"
        "Native" -> "native"
        FULL_NATIVE -> "full_native"
        "Banner" -> "banner"
        else -> return null
    }
    if (name == Event.POSITION.wire) return "ad_position_${type}_show_triggers"
    val suffix = when (name) {
        Event.START.wire -> "loads"
        Event.LOADED.wire -> "load_suc"
        Event.LOAD_FAIL.wire -> "load_fails"
        Event.IMPRESSION.wire -> "shows"
        Event.SHOW_FAIL.wire -> "show_fails"
        Event.CLICK.wire -> "clicks"
        Event.CLOSE.wire -> "close"
        Event.REWARD.wire -> "reward_earned"
        else -> return null
    }
    // 其余事件按实际平台和形态计数。无候选平台的失败没有对应计数器，不能归给任意平台。
    val prefix = when (platform) {
        "Admob" -> ""
        "GAM", "Pangle", "TopOn" -> "${platform.lowercase()}_"
        else -> return null
    }
    val placement = when {
        format == "Splash" && platform != "TopOn" -> "app_open_ad"
        format == FULL_NATIVE -> if (platform == "Pangle" || platform == "TopOn") "full_native" else "fullscreen_native_ad"
        format == "Banner" && platform == "TopOn" -> "banner"
        else -> "${type}_ad"
    }
    return "$prefix${placement}_total_$suffix"
}

/** 手动关闭来自单独的 IO 任务，须与事件消费者串行更新计数；本地旧数据异常不能中断收益分发。 */
@Synchronized
private fun withNumber(
    store: SharedPreferences?,
    name: String,
    fields: Map<String, Any>,
    format: String,
): Map<String, Any> {
    if (store == null || "number" in fields) return fields
    val key = counterKey(name, format, fields["ad_platform"] as? String) ?: return fields
    return try {
        val next = store.getInt(key, 0) + 1
        store.edit().putInt(key, next).apply()
        fields + ("number" to next)
    } catch (error: Exception) {
        CoreLogger.w("ReMax: 读取旧计数失败 key=$key", error)
        fields
    }
}

/** 全屏原生的宿主关闭按钮仅触发 SDK 的容器释放。主动关闭需要按原会话单独上报。 */
internal fun reportFullscreenNativeClose(sessionId: String) {
    val fields = interactions.manualClose(sessionId) ?: return
    // 按钮来自主线程，避免等待统计 SDK 初始化时阻塞 UI。
    hostEventScope.launch {
        try {
            ReportDataManager.reportData(Event.CLOSE.wire, withNumber(kv, Event.CLOSE.wire, fields, FULL_NATIVE))
        } catch (error: Exception) {
            CoreLogger.w("ReMax: 全屏原生关闭事件投递失败", error)
        }
    }
}

/** SDK 的点击和关闭事件缺少金额，仅从同会话已结算的曝光中补充。只缓存必要字段，不持有页面或素材。 */
internal class AdInteractions {
    private class Session {
        var fields: Map<String, Any>? = null
        var pendingClose = false
        var closed = false
        var rewarded = false
        val platformUnits = mutableSetOf<Pair<String, String>>()
        var sdkFields: Map<String, Any>? = null
        var sdkReported = false
    }

    private val recent = linkedMapOf<String, Session>()

    private fun session(id: String): Session = recent.getOrPut(id) {
        if (recent.size >= 128) recent.remove(recent.keys.first())
        Session()
    }

    /** 视图已绑定就允许关闭。先于 SDK 终态点关闭时，等拿到实际广告单元再投递。 */
    @Synchronized
    fun manualClose(id: String): Map<String, Any>? {
        val session = session(id)
        if (session.closed) return null
        session.pendingClose = true
        return session.fields?.let { enrich(id, it, closing = true) }
    }

    /** 曝光和曝光前释放都可能对应用户点击关闭，仅补已确认的手动关闭。 */
    @Synchronized
    fun outcome(id: String, fields: Map<String, Any>): Map<String, Any>? {
        val session = session(id)
        session.fields = fields.filterKeys { it in INTERACTION_FIELDS }
        return if (session.pendingClose) manualClose(id) else null
    }

    /** 对账只校正之后的交互，不重放已投递的关闭，也不改写首次曝光收益。 */
    @Synchronized
    fun adjusted(id: String, fields: Map<String, Any>) {
        val session = recent[id] ?: return
        val original = session.fields ?: return
        val value = (fields["value"] as? Number)?.toDouble() ?: return
        val currency = fields["currency"] as? String ?: return
        if (session.closed || !value.isFinite() || value < 0 || currency.isBlank()) return
        session.fields = original + fields.filterKeys { it == "value" || it == "currency" || it == "ad_source" ||
            it == "ad_source_id" || it == "ad_source_placement" }
    }

    /**
     * Bill 的 ad_sdk_impression 只认平台曝光回调。ReMax 的回调诊断没有形态，付费又可能先到。
     * 双向匹配最终单元，拒绝顺延前候选的迟到回调。诊断缺失不会影响任何结算。
     */
    @Synchronized
    fun sdkImpression(id: String, fields: Map<String, Any>, platformCallback: Boolean): Map<String, Any>? {
        val platform = fields["ad_platform"] as? String ?: return null
        val unit = fields["ad_unit_name"] as? String ?: return null
        val session = session(id)
        if (session.sdkReported) return null
        // 同会话顺延时，已释放单元也可能在赢家回调之后写入诊断。
        if (platformCallback) session.platformUnits.add(platform to unit)
        else session.sdkFields = fields.filterKeys { it in SDK_FIELDS }
        val settled = session.sdkFields ?: return null
        if (session.platformUnits.none { (p, u) -> p == settled["ad_platform"] && u == settled["ad_unit_name"] }) return null
        session.sdkReported = true
        session.platformUnits.clear()
        session.sdkFields = null
        return settled
    }

    @Synchronized
    fun reward(id: String) {
        session(id).rewarded = true
    }

    /** 优先保留平台提供的字段，点击和关闭均不经过收益分发。 */
    @Synchronized
    fun enrich(id: String, fields: Map<String, Any>, closing: Boolean): Map<String, Any>? {
        val session = session(id)
        if (closing && session.closed) return null
        if (closing) session.closed = true
        val result = (session.fields.orEmpty() + fields).toMutableMap()
        // 交互可能早于结算。保持旧控制器的字段类型和空值，不把交互的零值当作曝光结算。
        val platform = result["ad_platform"]
        result.putIfAbsent("value", 0.0)
        result.putIfAbsent("currency", if (platform == "Pangle" || platform == "TopOn") "USD" else "")
        result.putIfAbsent("ad_source", if (platform == "Pangle") "Pangle" else "")
        // 旧版激励关闭只看关闭当时已收到的奖励，迟到发奖不重发关闭。
        return if (closing && result["ad_format"] == AdFormat.REWARDED.wire && "isended" !in result) {
            result + ("isended" to if (session.rewarded) "true" else "")
        } else result
    }

    private companion object {
        val SDK_FIELDS = setOf("session_id", "ad_format", "actual_ad_format", "position", "ad_platform", "ad_unit_name")
        val INTERACTION_FIELDS = setOf(
            "session_id", "ad_format", "position", "ad_platform", "ad_unit_name", "ad_source", "value", "currency",
            "Is_Preloading", "ad_source_id", "ad_source_placement",
        )
    }
}

/**
 * 紧贴同步 show 调用，必须先登记，因 SDK 的后台消费者可能在 show 返回前收到事件。
 * 同格式请求也在队列占位，防止上次尚未处理的事件误取本次改道信息。
 */
internal fun <T> trackAdRequest(
    position: String,
    requested: AdFormat,
    totalBlockers: Set<Blocker> = emptySet(),
    activeFormat: AdFormat = requested,
    bidFailure: String? = null,
    show: () -> T,
): T {
    val request = AdRequest(
        position, analyticsAdFormat(requested.wire, position), analyticsAdFormat(activeFormat.wire, position),
        dailyLimitReason(totalBlockers), bidFailure,
    )
    synchronized(requests) {
        if (requests.size >= MAX_SESSIONS) requests.removeFirst()
        requests.addLast(request)
    }
    try {
        return show().also { result ->
            if (result is ShowResult.Submitted && request.attempt != null) {
                AdDisplayTracking.bindSession(request.attempt, result.sessionId)
            }
        }
    } catch (error: Throwable) {
        // SDK 参数校验等同步异常可能没有 ad_position，只撤回本次尚未消费的登记。
        synchronized(requests) { requests.remove(request) }
        throw error
    }
}

/**
 * 由 ReMax 在 IO 线程串行投递。只注册一次 EventSink，页面监听和 ads.events 不再重复上报收益。
 * 沿用 metrics 已注册的统计与收益上报器，宿主回调负责提现队列和本地账本。
 */
internal class RemaxAdEvents(
    private val targets: RemaxAdTargets,
    private val onAdRevenue: (RevenueAdData) -> Unit,
    private val report: (String, Map<String, Any>) -> Unit = ReportDataManager::reportData,
    private val reportByName: (String, String, Map<String, Any>) -> Unit = ReportDataManager::reportDataByName,
    private val reportRevenue: (RevenueAdData) -> Unit = RevenueAdManager::reportAdRevenue,
    private val history: AdInteractions = interactions,
    private val counterStore: SharedPreferences? = null,
    private val onAdClick: (Map<String, Any>) -> Unit = {},
    private val onExternalClick: (RevenueAdData) -> Unit = {},
) : EventSink {
    /** 只有生产入口使用 Core 的默认存储，独立测试可显式注入内存计数器。 */
    constructor(
        application: Application,
        onAdRevenue: (RevenueAdData) -> Unit,
        onExternalClick: (RevenueAdData) -> Unit,
    ) : this(
        RemaxAdTargets(application), onAdRevenue, counterStore = kv,
        onAdClick = RemaxAds::onAdClick, onExternalClick = onExternalClick,
    )

    private val requestedBySession = linkedMapOf<String, AdRequest>()
    private val terminalSessions = linkedSetOf<String>()
    private val terminalLoads = linkedSetOf<String>()

    // 普通加载和 Google 池的终态可能从两个后台队列进入，先去重再更新序号和填充目标。
    private fun firstLoadResult(id: String): Boolean = synchronized(terminalLoads) {
        if (!terminalLoads.add(id)) return false
        if (terminalLoads.size > MAX_SESSIONS) terminalLoads.remove(terminalLoads.first())
        true
    }

    /** 展示失败与曝光互斥。Banner 自动刷新复用容器，每一帧都有自己的 session_id。 */
    override fun record(name: String, attributes: Map<String, Any>) {
        val session = (attributes["session_id"] as? String)?.takeIf { it.isNotBlank() }
        if (name == "platform_callback") {
            if (session != null && attributes["callback"] == "impression") {
                reportSdkImpression(session, attributes, platformCallback = true)
            }
            return
        }
        if (name == Event.LOADED.wire || name == Event.LOAD_FAIL.wire) {
            val id = attributes["request_id"] as? String
            if (!id.isNullOrBlank() && !firstLoadResult(id)) return
        }
        val position = attributes["position"] as? String ?: ""
        val format = attributes["ad_format"] as? String ?: ""
        val actual = analyticsAdFormat(format, position)
        val terminal = name == Event.IMPRESSION.wire || name == Event.SHOW_FAIL.wire
        if (terminal && session != null) {
            if (!terminalSessions.add(session)) return
            if (terminalSessions.size > MAX_SESSIONS) terminalSessions.remove(terminalSessions.first())
        }
        val request = when {
            name == Event.POSITION.wire && attributes["show_trigger"] != "platform_refresh" ->
                registerSession(session, position)
            terminal -> requestedBySession.remove(session)
            else -> null
        }
        val entry = request?.entry ?: actual
        var attributed = if (entry == format) attributes else attributes + ("ad_format" to entry)
        if (name == Event.POSITION.wire) {
            attributed = AdDisplayTracking.bindPosition(request?.attempt, attributed)
        }
        // 新版普通加载不再附带 Google 池字段。池内补货由 RemaxInventoryEvents 提供实际容量。
        if (name in LOAD_EVENTS) {
            val platform = when (attributes["ad_platform"]) {
                Platform.ADMOB.wire -> Platform.ADMOB
                Platform.GAM.wire -> Platform.GAM
                else -> null
            }
            val type = AdFormat.entries.firstOrNull { it.wire == format }
            if (platform != null && type != null) {
                val capacity = RemaxAds.snapshot?.config?.preload?.get(Placement(platform, type))?.capacity ?: 1
                attributed = mapOf("Is_Preloading" to false, "ad_buff_size" to capacity) + attributed
            }
        }
        // SDK 只发毫秒。旧报表按向上取整的秒数统计普通加载，官方池另行计时。
        if (name == Event.LOADED.wire || name == Event.LOAD_FAIL.wire) {
            val latency = attributes["latency_ms"] as? Number
            if (latency != null && "pass_time" !in attributed) {
                attributed = attributed + ("pass_time" to ceil(latency.toDouble() / 1_000).toInt())
            }
        }
        // 旧版这些事件始终带来源字段。渠道收益仍然在 revenue() 独立回退到聚合平台。
        if ("ad_source" !in attributed && name in REQUIRED_SOURCE_EVENTS) {
            val default = if (attributes["ad_platform"] == "Pangle" && name != Event.LOAD_FAIL.wire) "Pangle" else ""
            attributed = attributed + ("ad_source" to default)
        }
        // 总控回退时最终限制属于插页。其他形态的顺延失败、在途请求和未知库存保留 SDK 原因。
        if (name == Event.SHOW_FAIL.wire && request != null && request.active == actual) {
            val sdkReason = attributes["reason"] as? String
            val reason = when (sdkReason) {
                AdErrorReason.FREQUENCY_CAPPED -> request.limitReason
                AdErrorReason.NO_INVENTORY -> request.bidFailure
                else -> null
            }
            if (reason != null && sdkReason != null) {
                attributed = attributed + mapOf("reason" to reason, "sdk_reason" to sdkReason)
            }
        }
        if (terminal && "is_preload" !in attributed) {
            // ReMax 展示只取就绪库存。普通请求和官方池都有来源 ID，平台自动刷新不复用首帧请求。
            // 旧版 is_preload 表示命中展示缓存，与 Google 是否使用官方池 Is_Preloading 是两个维度。
            val cached = attributed["show_trigger"] != "platform_refresh" &&
                ("request_id" in attributed || "pool_id" in attributed)
            attributed = attributed + ("is_preload" to cached)
        }
        // 同次展示的点击和曝光共用一个标识，优先使用平台提供的 ID。
        val unit = attributes["ad_unit_name"] as? String
        val fields = if ((name == Event.IMPRESSION.wire || name == Event.CLICK.wire) &&
            session != null && !unit.isNullOrBlank() && (attributed["ad_unique_id"] as? String).isNullOrBlank()
        ) attributed + ("ad_unique_id" to "${session}_$unit") else attributed
        when (name) {
            Event.IMPRESSION.wire -> impression(session, fields, actual)
            // 迟到的实际收益只用于对账，不能二次触发原始收益、折扣收益、目标事件和业务入账。
            Event.REVENUE_ADJUSTED.wire -> {
                if (session != null) history.adjusted(session, fields)
                dispatch(name) { reportByName("ThinkingData", name, fields) }
            }
            Event.SHOW_FAIL.wire -> {
                reportGeneral(name, fields, actual)
                if (actual == FULL_NATIVE && session != null && fields["reason"] == "released_before_impression") {
                    history.outcome(session, fields + ("ad_format" to actual))?.let { close ->
                        reportGeneral(Event.CLOSE.wire, close, actual)
                    }
                }
            }
            Event.REWARD.wire -> {
                if (session != null) history.reward(session)
                reportGeneral(name, fields, actual)
            }
            Event.CLICK.wire, Event.CLOSE.wire -> {
                val event = if (session == null) fields else history.enrich(session, fields, name == Event.CLOSE.wire)
                if (event != null) reportGeneral(name, event, actual)
                // 重复点击逐次交给原有保护规则，不与曝光结算一起按会话去重。
                if (name == Event.CLICK.wire && event != null) {
                    dispatch("MMUP 点击") { revenue(event, actual, click = true)?.let(onExternalClick) }
                    dispatch("重复点击保护") { onAdClick(event) }
                }
            }
            else -> {
                reportGeneral(name, fields, if (name == Event.POSITION.wire) entry else actual)
                if (name == Event.LOADED.wire) dispatch("广告填充目标") { targets.filled(actual) }
            }
        }
    }

    private fun impression(session: String?, fields: Map<String, Any>, actual: String) {
        // 数数保留入口和实际形态两个维度。仅全屏补发旧 SDK 曝光事件，不带金额、也不参与结算。
        val impression = fields + ("actual_ad_format" to actual)
        if (session != null && actual in FULLSCREEN_FORMATS) {
            reportSdkImpression(session, impression, platformCallback = false)
        }
        // 通用事件会再投递一遍 Firebase，曝光只能定向发数数，Firebase 沿用独立收益分配规则。
        val name = Event.IMPRESSION.wire
        dispatch(name) { reportByName("ThinkingData", name, withNumber(counterStore, name, impression, actual)) }
        if (session != null) {
            // 交互始终按实际形态归因，只有展示入口与终态使用竞价前的请求形态。
            history.outcome(session, fields + ("ad_format" to actual))?.let { close ->
                reportGeneral(Event.CLOSE.wire, close, actual)
            }
        }
        // SDK 的有效曝光总有会话。缺少去重依据时只保留诊断样本，不能重复入账。
        if (session == null) return
        val data = revenue(fields, actual) ?: return
        dispatch("Adjust/Firebase") { reportRevenue(data) }
        dispatch("onAdRevenue") { onAdRevenue(data) }
        dispatch("广告目标") { targets.impression(data) }
    }

    private fun reportSdkImpression(session: String, fields: Map<String, Any>, platformCallback: Boolean) {
        val event = history.sdkImpression(session, fields, platformCallback) ?: return
        dispatch("ad_sdk_impression") { reportByName("ThinkingData", "ad_sdk_impression", event) }
    }

    /** 防重后才累加相应事件的序号，不给额外的曝光兼容事件或对账事件编号。 */
    private fun reportGeneral(name: String, fields: Map<String, Any>, format: String) {
        dispatch(name) { report(name, withNumber(counterStore, name, fields, format)) }
    }

    /** ReMax 的首次赢家与顺延后的展示形态可以不同。按调用顺序登记入口形态，终态用 session_id 匹配。 */
    private fun registerSession(session: String?, position: String): AdRequest? {
        val request = synchronized(requests) {
            val index = requests.indexOfFirst { it.position == position }
            if (index < 0) null else requests.removeAt(index)
        } ?: return null
        if (session != null) {
            requestedBySession[session] = request
            if (requestedBySession.size > MAX_SESSIONS) requestedBySession.remove(requestedBySession.keys.first())
        }
        return request
    }

    /** SDK 给的是每次曝光的主币种金额，零值兜底同样上报，不能再按 eCPM 除千。 */
    private fun revenue(fields: Map<String, Any>, actual: String, click: Boolean = false): RevenueAdData? {
        val value = (fields["value"] as? Number)?.toDouble() ?: return null
        val currency = fields["currency"] as? String ?: return null
        if (!value.isFinite() || value < 0 || (!click && currency.isBlank())) return null
        val platform = fields["ad_platform"] as? String ?: ""
        val unit = fields["ad_unit_name"] as? String ?: ""
        // TopOn 横幅、全屏原生过去用 placementId。ad_unit_name 就是传给平台的 placementId，
        // ad_source_placement 则优先返回 scenarioId。其他形态保留平台值，不能回退成宿主 position。
        val useTopOnUnit = platform == "TopOn" && unit.isNotBlank() && (actual == "Banner" || actual == FULL_NATIVE)
        return RevenueAdData(
            revenue = RevenueInfo(value, currency),
            adRevenueNetwork = (fields["ad_source"] as? String).orEmpty().ifBlank { platform },
            adRevenueUnit = unit,
            adRevenuePlacement = if (useTopOnUnit) unit else (fields["ad_source_placement"] as? String).orEmpty(),
            adFormat = actual,
            platform = platform,
            adSourceId = (fields["ad_source_id"] as? String).orEmpty().ifBlank { unit },
        )
    }

    /** 单通道异常不重放已发送的事件，也不能阻断其它通道和业务入账。 */
    private inline fun dispatch(channel: String, action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            CoreLogger.w("ReMax: $channel 投递失败", error)
        }
    }

    private companion object {
        val LOAD_EVENTS = setOf(Event.START.wire, Event.LOADED.wire, Event.LOAD_FAIL.wire)
        val FULLSCREEN_FORMATS = setOf(FULL_NATIVE, AdFormat.OPEN.wire, AdFormat.INTERSTITIAL.wire, AdFormat.REWARDED.wire)
        val REQUIRED_SOURCE_EVENTS = setOf(
            Event.LOADED.wire, Event.LOAD_FAIL.wire, Event.IMPRESSION.wire, Event.REWARD.wire,
            Event.EXHAUSTED.wire, Event.CAPACITY.wire,
        )
    }
}
