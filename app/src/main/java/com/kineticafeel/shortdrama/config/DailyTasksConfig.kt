package com.kineticafeel.shortdrama.config

import android.content.Context
import org.json.JSONObject

enum class DailyTaskKind(val wire: String) {
    PROGRESS("progress"),
    NOTIFICATION_PERMISSION("notification_permission"),
    FLOATING_PERMISSION("floating_permission");

    companion object {
        fun fromWire(value: String): DailyTaskKind =
            entries.firstOrNull { it.wire == value } ?: PROGRESS
    }
}

/**
 * 一个每日任务的静态配置（来自 assets/reward/daily_tasks_config.json）。
 *
 * @param id      任务标识，与 [com.kineticafeel.shortdrama.data.economy.TaskProgressRepository] 常量一致
 * @param kind    区分累计进度、通知授权和悬浮窗授权
 * @param tiers   从包内任务资源读取的达标目标，按升序与金币金额数组的索引对应
 * @param desc    各语言进度文案模板（key=BCP-47 tag），模板中 %1$d 替换为「当前档位目标值」
 */
data class DailyTaskConfig(
    val id: String,
    val kind: DailyTaskKind,
    val tiers: List<Int>,
    val desc: Map<String, String>,
) {
    /** 取 [tag] 对应文案模板，缺失回退英文，再缺失回退首个可用值。 */
    fun descTemplate(tag: String): String =
        desc[tag] ?: desc["en"] ?: desc.values.firstOrNull() ?: "%1\$d"
}

/**
 * 每日任务配置加载器，对应 assets/reward/daily_tasks_config.json。
 * 解析失败 / 文件缺失时回退空列表（页面不展示任何任务）。
 */
object DailyTasksConfigLoader {

    private const val FILE_NAME = "reward/daily_tasks_config.json"

    fun load(context: Context): List<DailyTaskConfig> = runCatching {
        val raw = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
        val arr = JSONObject(raw).optJSONArray("tasks") ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (!obj.optBoolean("enabled", true)) continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val kind = DailyTaskKind.fromWire(obj.optString("kind", "progress"))

                val tiers = obj.optJSONArray("tiers")?.let { a ->
                    List(a.length()) { a.optInt(it) }
                }.orEmpty()
                if (tiers.isEmpty() || tiers.any { it <= 0 }) continue

                val descObj = obj.optJSONObject("desc")
                val desc = buildMap {
                    descObj?.keys()?.forEach { key -> put(key, descObj.optString(key)) }
                }

                add(
                    DailyTaskConfig(
                        id = id,
                        kind = kind,
                        tiers = tiers,
                        desc = desc,
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}
