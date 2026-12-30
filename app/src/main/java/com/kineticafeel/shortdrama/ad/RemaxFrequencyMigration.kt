package com.kineticafeel.shortdrama.ad

import android.content.Context
import android.content.SharedPreferences
import com.remax.ads.AdFormat
import net.corekit.core.log.CoreLogger
import java.time.LocalDate

/** 在首次创建 ReMax 的频控计数器前执行。只读旧文件，绝不覆盖已写入的新计数。 */
internal fun migrateAdFrequency(context: Context) {
    try {
        val target = context.getSharedPreferences("remax.frequency", Context.MODE_PRIVATE)
        migrateAdFrequency(target, LocalDate.now()) { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all
        }
    } catch (error: Exception) {
        CoreLogger.w("ReMax 读取旧版频控失败", error)
    }
}

internal fun migrateAdFrequency(
    target: SharedPreferences,
    today: LocalDate,
    readLegacy: (String) -> Map<String, *>,
) {
    if (target.all.isNotEmpty()) return
    val day = today.toString()
    // FrequencyCounters 首次写入时若 day 不匹配会清理未读到的其它形态计数。
    val editor = target.edit().putString("day", day)
    for (platform in listOf("Total", "Admob", "GAM", "Pangle", "TopOn")) {
        for (format in AdFormat.entries) {
            // 全屏原生和原生条共用 Native 频控。总次数与平台次数各自迁移，不交叉累加。
            val names = if (format == AdFormat.NATIVE) listOf("Native", "FullNative") else listOf(format.wire)
            val prefix = if (platform == "Total") format.wire else "${format.wire}.$platform"
            var shows = 0L
            var clicks = 0L
            var last = 0L
            for (name in names) {
                val values = readLegacy("ad_config_${platform}_$name")
                // 最小展示间隔可以跨午夜，展示及点击次数则只认当前自然日。
                last = maxOf(last, values["last_show_time"] as? Long ?: 0L)
                if (values["last_date"] != day) continue
                shows += (values["daily_show_count"] as? Int ?: 0).coerceAtLeast(0)
                clicks += (values["daily_click_count"] as? Int ?: 0).coerceAtLeast(0)
            }
            if (shows > 0) editor.putInt("$prefix.$day.shows", shows.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            if (clicks > 0) editor.putInt("$prefix.$day.clicks", clicks.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            if (last > 0) editor.putLong("$prefix.last", last)
        }
    }
    if (!editor.commit()) {
        CoreLogger.w("ReMax 升级频控写盘失败，当前进程继续使用内存计数")
    }
}
