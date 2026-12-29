package com.kineticafeel.shortdrama.config

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.corekit.core.log.CoreLogger

/** 悬浮窗提醒在线开关：统一控制首次授权弹框及任务入口，默认开启。 */
object FloatingRemindersConfig {
    const val REMOTE_KEY = "floating_reminders_enabled"
    const val DEFAULT_ENABLED = true
    private const val LOG = "FloatingRemindersConfig"
    private var state = FloatingRemindersState(DEFAULT_ENABLED)

    internal val currentEnabled: Boolean get() = state.currentEnabled

    /** 同步恢复 Firebase 上次激活值，首次安装或非法值默认开启。 */
    fun initialize() {
        val raw = RemoteConfigCenter.getString(REMOTE_KEY)
        val enabled = parse(raw)
        state = FloatingRemindersState(enabled)
    }

    suspend fun refreshFromRemote() {
        RemoteConfigCenter.awaitReady()
        val raw = RemoteConfigCenter.getString(REMOTE_KEY)
        val enabled = parse(raw)
        state.complete(enabled)
    }

    /** 与其它启动参数并行等待；本次启动固定结果，避免晚到配置反复显隐弹框。 */
    suspend fun resolveForStartup(): Boolean {
        val decision = state.resolveForStartup()
        CoreLogger.d(
            "$LOG: 启动配置已确定，参数名=$REMOTE_KEY，远程配置已就绪=${decision.remoteReady}，" +
                "开关=${decision.enabled}，处理=${if (decision.enabled) "允许悬浮窗流程" else "跳过悬浮窗流程"}"
        )
        return decision.enabled
    }

    // getBoolean 缺省返回 false，无法满足本开关缺失时默认 true 的约定。
    internal fun parse(raw: String): Boolean =
        raw.trim().lowercase().toBooleanStrictOrNull() ?: DEFAULT_ENABLED
}

internal data class FloatingRemindersDecision(val enabled: Boolean, val remoteReady: Boolean)

internal class FloatingRemindersState(initialEnabled: Boolean) {
    private val value = MutableStateFlow(FloatingRemindersDecision(initialEnabled, remoteReady = false))

    val currentEnabled: Boolean get() = value.value.enabled

    fun complete(enabled: Boolean) {
        value.value = FloatingRemindersDecision(enabled, remoteReady = true)
    }

    suspend fun resolveForStartup(): FloatingRemindersDecision =
        withTimeoutOrNull(1_500L) { value.first { it.remoteReady } } ?: value.value
}
