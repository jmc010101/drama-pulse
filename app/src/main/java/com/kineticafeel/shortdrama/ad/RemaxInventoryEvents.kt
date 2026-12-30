package com.kineticafeel.shortdrama.ad

import android.os.SystemClock
import com.remax.ads.AdConfig
import com.remax.ads.AdFormat
import com.remax.ads.DiagnosticSink
import com.remax.ads.Event
import com.remax.ads.EventSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger
import net.corekit.metrics.data.AdDisplayTracking
import java.util.UUID
import kotlin.math.ceil

/**
 * 官方池不走普通的 ad_loaded。沿用 Bill 的 GoogleNextGenPreloadEventTracker，启动、取出、
 * 耗尽或失败重试开启一轮，首个结果关闭本轮。一个池可以补货多次，停池后的迟到结果无效。
 */
internal class RemaxInventoryEvents(
    private val sink: EventSink,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1)),
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : DiagnosticSink {
    private data class Attempt(val fields: Map<String, Any>, val started: Long)

    private val pending = mutableMapOf<String, Attempt>()
    private var startupPools: MutableSet<Triple<String, String, String>>? = mutableSetOf()

    // 平台回调在主线程送达。全屏原生只消费当前会话的曝光信号，不等待 IO 上报或收益结算。
    private val impressions = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val platformImpressions = impressions.asSharedFlow()

    /** Bill 在首次配置完成时还会报告未开启的 Google 池。已经建过池的单元由 SDK 自行报告停池。 */
    fun reportInitialDisabledPools(config: AdConfig) {
        scope.launch {
            val seen = startupPools ?: return@launch
            startupPools = null
            for ((placement, policy) in config.preload) {
                val (platform, format) = placement
                if (policy.enabled || !platform.google || format == AdFormat.NATIVE || format == AdFormat.BANNER) continue
                val unit = config.units[placement]?.firstOrNull(String::isNotBlank) ?: continue
                if (Triple(platform.wire, format.wire, unit) in seen) continue
                report(Event.POOL_STOP.wire, mapOf(
                    "ad_platform" to platform.wire, "ad_format" to format.wire,
                    "ad_unit_name" to unit, "ad_buff_size" to policy.capacity, "position" to "",
                ))
            }
        }
    }

    override fun record(name: String, attributes: Map<String, Any>) {
        // 诊断回调可在主线程触发。仅筛选需要的事件，避免复制/排队整个诊断流。
        if (name == "platform_callback" && attributes["callback"] == "impression" && "banner_session_id" !in attributes) {
            // 已失效候选也可能迟到。只有活跃广告的真实平台曝光可在任务结束前确认当前会话。
            val id = attributes["session_id"] as? String
            val position = attributes["position"] as? String
            if (attributes["disposed"] == false && id != null && position != null) {
                AdDisplayTracking.confirmPlatformImpression(id, position)
                if (isFullscreenNativePosition(position) && id.isNotBlank()) impressions.tryEmit(id)
            }
            // 只交给兼容层匹配实际曝光，不投递任何诊断中的金额和业务事件副本。
            scope.launch { report(name, attributes) }
            return
        }
        if (name == "ad_discarded" && attributes["reason"] == "expired") {
            scope.launch {
                report("ad_timeout_cache", attributes.filterKeys {
                    it == "position" || it == "ad_format" || it == "ad_unit_name" || it == "ad_platform"
                })
            }
            return
        }
        if (name != Event.POOL_START.wire && name != Event.POOL_STOP.wire && name != Event.EXHAUSTED.wire &&
            name != "ad_preload_take" && name != "ad_preload_result"
        ) return
        val id = attributes["pool_id"] as? String ?: return
        val time = now()
        scope.launch {
            if (name == Event.POOL_START.wire || name == Event.POOL_STOP.wire) {
                startupPools?.add(Triple(
                    attributes["ad_platform"].toString(), attributes["ad_format"].toString(),
                    attributes["ad_unit_name"].toString(),
                ))
            }
            when (name) {
                Event.POOL_STOP.wire -> pending.remove(id)
                "ad_preload_result" -> {
                    if (attributes["pool_active"] != true) return@launch
                    val result = attributes["result"]
                    if (result != "loaded" && result != "failed" && result != "start_failed") return@launch
                    val attempt = pending.remove(id) ?: return@launch
                    val fields = attempt.fields + ("pass_time" to ceil((time - attempt.started) / 1000.0).toInt())
                    if (result == "loaded") {
                        report(Event.LOADED.wire, fields + ("ad_source" to (attributes["ad_source"] ?: "")))
                    } else {
                        report(Event.LOAD_FAIL.wire, fields + ("reason" to result.toString()))
                        if (result == "failed") begin(id, attributes, time)
                    }
                }
                "ad_preload_take" -> if (attributes["result"] == "taken") begin(id, attributes, time)
                else -> begin(id, attributes, time)
            }
        }
    }

    private fun begin(id: String, values: Map<String, Any>, time: Long) {
        if (id in pending) return
        val unit = values["ad_unit_name"] as? String ?: return
        val platform = values["ad_platform"] as? String ?: return
        val format = values["ad_format"] as? String ?: return
        val fields = buildMap<String, Any> {
            put("pool_id", id)
            put("request_id", UUID.randomUUID().toString())
            put("position", values["position"] ?: "")
            put("ad_unit_name", unit)
            put("ad_platform", platform)
            put("ad_format", format)
            put("Is_Preloading", true)
            values["ad_buff_size"]?.let { put("ad_buff_size", it) }
        }
        pending[id] = Attempt(fields, time)
        report(Event.START.wire, fields)
    }

    private fun report(name: String, fields: Map<String, Any>) {
        try {
            sink.record(name, fields)
        } catch (error: Exception) {
            CoreLogger.w("ReMax: 库存事件投递失败", error)
        }
    }
}
