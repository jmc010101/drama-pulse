package com.kineticafeel.shortdrama.ad

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import net.corekit.core.ads.RevenueAdData
import net.corekit.core.log.CoreLogger
import net.corekit.core.report.ReportDataManager
import org.json.JSONArray
import kotlin.math.roundToLong

/**
 * 接续旧版 enableAdTargetEvents 的投放目标。沿用线上配置、存储文件和计数键，
 * 升级时保留累计进度与只上报一次的标记。普通加载与 Google 官方池的回调来自不同线程，共用一把锁更新目标。
 */
internal class RemaxAdTargets(
    private val preferences: SharedPreferences,
    private val readValue: (String) -> String?,
    private val report: (String) -> Unit,
) {
    constructor(application: Application) : this(
        application.getSharedPreferences("bill_ad_target_events", Context.MODE_PRIVATE),
        { RemaxAds.readValue(it) },
        { ReportDataManager.reportData(it, emptyMap()) },
    )

    /** 次数以次计，累计收益以美元 micros 计，两个单位沿用各自旧键。 */
    private data class Target(
        val name: String,
        val types: Set<String>,
        val threshold: Long,
        val reset: Boolean,
        val minEcpm: Double,
    )

    private val cache = mutableMapOf<String, Pair<String, List<Target>>>()

    /** 平台真实填充时累计，展示、展示失败和刷新曝光不额外累加。 */
    fun filled(format: String) = update(FILL, format, 1)

    /** IPU 只在门槛为零或 eCPM 严格超过门槛时计次；收益目标逐条四舍五入后累计。 */
    fun impression(data: RevenueAdData) {
        if (!data.revenue.currencyCode.equals("USD", ignoreCase = true)) return
        val usd = data.revenue.value
        update(IPU, data.adFormat, 1, usd * 1_000)
        val micros = (usd * MICROS_PER_USD).roundToLong()
        if (micros > 0) update(REVENUE, data.adFormat, micros)
    }

    @Synchronized
    private fun update(key: String, format: String, delta: Long, ecpm: Double = 0.0) {
        val type = when (format) {
            "Splash" -> "SP"
            "Interstitial" -> "IV"
            "Rewarded" -> "RV"
            "Native" -> "NA"
            "FullNative" -> "FULLNA"
            "Banner" -> "BA"
            else -> return
        }
        for (target in targets(key)) {
            if (type !in target.types || (target.minEcpm > 0 && ecpm <= target.minEcpm)) continue
            val prefix = "$key:${target.name}"
            if (!target.reset && preferences.getBoolean("$prefix:triggered", false)) continue
            val counter = if (key == REVENUE) "$prefix:micros" else "$prefix:count"
            val total = preferences.getLong(counter, 0L) + delta
            val reached = total >= target.threshold
            // 命中后可循环的目标清零，否则持久化已触发标记，避免重启后重复投递。
            preferences.edit().putLong(counter, if (reached && target.reset) 0L else total)
                .apply { if (reached && !target.reset) putBoolean("$prefix:triggered", true) }
                .apply()
            if (reached) {
                try {
                    report(target.name)
                } catch (error: Exception) {
                    // 与 Bill 的单目标异常隔离一致，继续处理本次填充或曝光的其他目标。
                    CoreLogger.w("ReMax 投放目标上报失败 ${target.name}", error)
                }
            }
        }
    }

    /** 只读已激活配置，内容变化后再解析。无效 JSON 沿用上次成功解析的目标，空数组显式清空。 */
    private fun targets(key: String): List<Target> {
        val previous = cache[key]
        val raw = readValue(key)?.takeIf { it.isNotBlank() } ?: return previous?.second.orEmpty()
        if (raw == previous?.first) return previous.second
        val entries = raw.adConfigJsonValue() as? JSONArray ?: return previous?.second.orEmpty()
        val parsed = runCatching { parse(key, entries) }.getOrNull() ?: return previous?.second.orEmpty()
        cache[key] = raw to parsed
        return parsed
    }

    private fun parse(key: String, entries: JSONArray): List<Target> = buildList {
        for (i in 0 until entries.length()) {
            val item = entries.getJSONObject(i)
            if (item.has("enabled") && !item.getBoolean("enabled")) continue
            val name = item.optString("name")
            if (name.isBlank() || !item.has("ad_types")) continue
            val types = item.getJSONArray("ad_types")
            if (types.length() == 0) continue
            val threshold = when (key) {
                REVENUE -> {
                    val usd = if (item.has("revenue")) item.getDouble("revenue") else 1.0
                    if (!usd.isFinite() || usd <= 0) continue
                    (usd * MICROS_PER_USD).roundToLong()
                }
                else -> {
                    val field = if (key == IPU) "ipu" else "fpu"
                    val count = if (item.has(field)) item.getDouble(field) else 10.0
                    require(count == count.toInt().toDouble())
                    count.toLong()
                }
            }
            val ecpm = if (key != IPU) 0.0 else if (item.has("ecpm")) item.getDouble("ecpm") else 8.0
            if (threshold < 0 || !ecpm.isFinite() || ecpm < 0) continue
            val formats = (0 until types.length()).map { types.getString(it).trim().uppercase() }.toSet()
            val reset = !item.has("reset_after_trigger") || item.getBoolean("reset_after_trigger")
            add(Target(name, formats, threshold, reset, ecpm))
        }
    }

    private companion object {
        const val IPU = "AD_Count2"
        const val FILL = "adfill_target_fpu"
        const val REVENUE = "adtarget_total_revenue"
        const val MICROS_PER_USD = 1_000_000.0
    }
}
