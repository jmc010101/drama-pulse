package com.kineticafeel.shortdrama.config

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.corekit.core.log.CoreLogger

/** 仅控制安装后的第一次冷启动开屏；后续冷启动、热启动及其它广告沿用现有开关。 */
object ColdSplashConfig {
    const val REMOTE_KEY = "cold_splash_enabled"
    const val DEFAULT_ENABLED = true
    private const val LOG = "ColdSplashConfig"
    private var state = ColdSplashState(DEFAULT_ENABLED)

    /** 同步恢复 Firebase 上次激活值，首次安装或非法值默认开启。 */
    fun initialize(context: Context) {
        val raw = RemoteConfigCenter.getString(REMOTE_KEY)
        val enabled = parse(raw)
        val startupStore = ColdSplashStartupStore(
            context.getSharedPreferences("cold_splash", Context.MODE_PRIVATE),
            // 兼容升级用户，在 MainActivity 写入本次启动埋点前读取历史记录。
            hasLaunchedBefore = context.getSharedPreferences("cashdrama_analytics", Context.MODE_PRIVATE)
                .getBoolean("app_launch_reported", false),
        )
        state = ColdSplashState(enabled, startupStore::consumeFirstStartup, initialRaw = raw)
        CoreLogger.d("$LOG: initialized, key=$REMOTE_KEY, raw=$raw, enabled=$enabled")
    }

    suspend fun refreshFromRemote() {
        RemoteConfigCenter.awaitReady()
        val raw = RemoteConfigCenter.getString(REMOTE_KEY)
        val enabled = parse(raw)
        state.complete(enabled, raw)
        CoreLogger.d("$LOG: loaded, key=$REMOTE_KEY, raw=$raw, enabled=$enabled")
    }

    /** 与首页参数并行等待，避免网络异常卡住开屏；本次决定后不会因晚到配置追加广告。 */
    suspend fun resolveForStartup(): Boolean {
        val decision = state.resolveForStartup()
        CoreLogger.d(
            "$LOG: startup resolved, key=$REMOTE_KEY, isFirstStartup=${decision.isFirstStartup}, " +
                "raw=\"${decision.raw}\", remoteReady=${decision.remoteReady}, " +
                "enabled=${decision.enabled}, action=${if (decision.enabled) "allow" else "skip"}"
        )
        return decision.enabled
    }

    // getBoolean 缺省返回 false，无法满足本开关缺失时默认 true 的约定。
    internal fun parse(raw: String): Boolean =
        raw.trim().lowercase().toBooleanStrictOrNull() ?: DEFAULT_ENABLED
}

internal data class ColdSplashDecision(
    val enabled: Boolean,
    val remoteReady: Boolean,
    val raw: String = "",
    val isFirstStartup: Boolean = true,
)

internal class ColdSplashState(
    initialEnabled: Boolean,
    private val consumeFirstStartup: () -> Boolean = { true },
    initialRaw: String = "",
) {
    private val value = MutableStateFlow(ColdSplashDecision(initialEnabled, remoteReady = false, raw = initialRaw))

    fun complete(enabled: Boolean, raw: String = "") {
        value.value = ColdSplashDecision(enabled, remoteReady = true, raw = raw)
    }

    suspend fun resolveForStartup(): ColdSplashDecision {
        // 在等配置/加载广告前消费；首次跳过、无填充或中断均不延续到下一次启动。
        if (!consumeFirstStartup()) return value.value.copy(enabled = true, isFirstStartup = false)
        return withTimeoutOrNull(1_500L) { value.first { it.remoteReady } } ?: value.value
    }
}

internal class ColdSplashStartupStore(
    private val preferences: SharedPreferences,
    hasLaunchedBefore: Boolean = false,
) {
    init {
        if (hasLaunchedBefore) {
            preferences.edit().putBoolean("first_startup_consumed", true).apply()
        }
    }

    @Synchronized
    fun consumeFirstStartup(): Boolean {
        if (preferences.getBoolean("first_startup_consumed", false)) return false
        preferences.edit().putBoolean("first_startup_consumed", true).apply()
        return true
    }
}
