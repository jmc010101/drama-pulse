package com.kineticafeel.shortdrama.config

import android.content.Context
import org.json.JSONObject

/**
 * 单个 Tab 的开关配置，对应 assets/app/tab_config.json 中的一项。
 *
 * @param key     与 [com.kineticafeel.shortdrama.ui.navigation.TabRegistry] 中注册的页面 key 对应
 * @param title   Tab 文案（为空则使用代码中注册的默认文案）
 * @param enabled 是否展示该 Tab
 */
data class TabConfig(
    val key: String,
    val title: String,
    val enabled: Boolean,
)

/**
 * 从 assets/app/tab_config.json 读取底部 Tab 的开关配置。
 * 解析失败时回退到 [DEFAULT]，保证 App 永远有可用的底部导航。
 */
object TabConfigLoader {

    private const val FILE_NAME = "app/tab_config.json"

    val DEFAULT: List<TabConfig> = listOf(
        TabConfig("discover", "Discover", true),
        TabConfig("for_you", "For u", true),
        TabConfig("tasks", "Tasks", true),
        TabConfig("profile", "Profile", true),
    )

    fun load(context: Context): List<TabConfig> = runCatching {
        val raw = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
        val tabs = JSONObject(raw).getJSONArray("tabs")
        buildList {
            for (i in 0 until tabs.length()) {
                val item = tabs.getJSONObject(i)
                val key = item.optString("key").trim()
                if (key.isEmpty()) continue
                add(
                    TabConfig(
                        key = key,
                        title = item.optString("title").trim(),
                        enabled = item.optBoolean("enabled", true),
                    )
                )
            }
        }.ifEmpty { DEFAULT }
    }.getOrDefault(DEFAULT)
}
