package com.kineticafeel.shortdrama.config

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import org.json.JSONObject

/**
 * 金钱相关功能的总开关，对应 assets/app/money_config.json 的 "enabled"。
 *
 * 一个开关统一控制以下入口（首个版本为 false，整体不启用 / 隐藏）：
 *  - 个人页「余额」卡片（Balance + Withdraw）
 *  - 首页右上角金币入口（顶栏金币余额）
 *  - 首页右下角提现入口（悬浮 Withdraw 按钮）
 */
object MoneyConfigLoader {

    private const val FILE_NAME = "app/money_config.json"

    /** 读取总开关；解析失败或文件缺失时回退 false（不展示任何金钱相关内容）。 */
    fun load(context: Context): Boolean = runCatching {
        val raw = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
        JSONObject(raw).optBoolean("enabled", false)
    }.getOrDefault(false)
}

/**
 * 全局可读的金钱功能总开关。在 MainScreen 加载一次并 provide，
 * 任意 Composable 通过 `LocalMoneyEnabled.current` 读取。默认 false。
 */
val LocalMoneyEnabled = staticCompositionLocalOf { false }
