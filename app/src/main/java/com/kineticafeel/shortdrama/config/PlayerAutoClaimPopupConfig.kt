package com.kineticafeel.shortdrama.config

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.corekit.core.log.CoreLogger
import org.json.JSONObject

/**
 * 播放器环形奖励的自动提醒弹框模式。在线 JSON 用可读的模式块表达：
 *  - `noPopup`：关闭，完全保持现有手动领取行为；
 *  - `episodeInterval`：每完整播放 N 集获得一次提醒机会，在后续环形进度满格时提醒；
 *  - `ringComplete`：每轮环形进度首次满格时提醒一次。
 *
 * 本开关只决定“环形奖励弹框”的自动出现时机，不改变环形奖励原有的手动领取、
 * 广告和发奖链路；所有启用金钱功能的地区共用。
 */
enum class PlayerAutoClaimPopupMode {
    DISABLED,
    EPISODE_INTERVAL,
    RING_COMPLETE,
}

data class PlayerAutoClaimPopupConfig(
    val mode: PlayerAutoClaimPopupMode,
    val episodeInterval: Int,
) {
    companion object {
        const val DEFAULT_EPISODE_INTERVAL = 2
        const val MAX_EPISODE_INTERVAL = 100

        val DEFAULT = PlayerAutoClaimPopupConfig(
            mode = PlayerAutoClaimPopupMode.DISABLED,
            episodeInterval = DEFAULT_EPISODE_INTERVAL,
        )
    }
}

/** 外部模式覆盖的本地持久化；在线配置继续由 [PlayerAutoClaimPopupOnlineConfig] 独立维护。 */
internal class PlayerAutoClaimPopupOverrideStore(
    private val preferences: SharedPreferences,
) {
    fun read(): PlayerAutoClaimPopupMode? = preferences
        .getString(KEY_MODE_OVERRIDE, null)
        ?.let { stored ->
            PlayerAutoClaimPopupMode.entries.firstOrNull { it.name == stored }
        }

    fun write(mode: PlayerAutoClaimPopupMode?) {
        preferences.edit().apply {
            if (mode == null) remove(KEY_MODE_OVERRIDE)
            else putString(KEY_MODE_OVERRIDE, mode.name)
        }.apply()
    }

    private companion object {
        const val KEY_MODE_OVERRIDE = "mode_override"
    }
}

/** 播放器自动提醒弹框的 Firebase Remote Config 约定与解析入口。 */
object PlayerAutoClaimPopupOnlineConfig {
    private const val LOG = "PlayerAutoClaimPopupConfig"
    private const val PREFS_NAME = "player_auto_claim_popup_config"
    private val configLock = Any()
    private var onlineConfig = PlayerAutoClaimPopupConfig.DEFAULT
    private var modeOverride: PlayerAutoClaimPopupMode? = null
    private var overrideStore: PlayerAutoClaimPopupOverrideStore? = null
    private val _config = MutableStateFlow(PlayerAutoClaimPopupConfig.DEFAULT)

    /**
     * 播放器使用的有效配置：外部模式覆盖优先，否则使用 Application 启动时拉取的在线配置。
     * 在线配置的拉取与缓存不受覆盖影响。
     */
    val config: StateFlow<PlayerAutoClaimPopupConfig> = _config.asStateFlow()

    /**
     * String / JSON，三个模式块必须且只能有一个 `enable=true`：
     * `{"noPopup":{"enable":true},"episodeInterval":{"enable":false,"episodeInterval":2},
     *   "ringComplete":{"enable":false}}`。
     */
    const val REMOTE_KEY = "player_auto_claim_popup_config"

    private const val NO_POPUP_KEY = "noPopup"
    private const val EPISODE_INTERVAL_KEY = "episodeInterval"
    private const val RING_COMPLETE_KEY = "ringComplete"
    private const val ENABLE_KEY = "enable"

    /** App 启动时同步恢复持久化覆盖，确保首个播放器页面也使用覆盖后的模式。 */
    fun initialize(context: Context) {
        val effective: PlayerAutoClaimPopupConfig
        val persistedMode: PlayerAutoClaimPopupMode?
        synchronized(configLock) {
            val store = PlayerAutoClaimPopupOverrideStore(
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            )
            overrideStore = store
            persistedMode = store.read()
            modeOverride = persistedMode
            effective = publishEffectiveConfigLocked()
        }
        CoreLogger.d(
            "$LOG: persisted mode override loaded, key=$REMOTE_KEY, " +
                "modeOverride=$persistedMode, effectiveMode=${effective.mode}, " +
                "episodeInterval=${effective.episodeInterval}"
        )
    }

    /** Application 初始化阶段等待统一拉取完成，读取、解析、缓存并打印一次专属日志。 */
    suspend fun refreshFromRemote(): PlayerAutoClaimPopupConfig {
        RemoteConfigCenter.awaitReady()
        val rawJson = RemoteConfigCenter.getString(REMOTE_KEY)
        val resolved = parse(rawJson)
        val effective = synchronized(configLock) {
            onlineConfig = resolved
            publishEffectiveConfigLocked()
        }
        CoreLogger.d(
            "$LOG: loaded key=$REMOTE_KEY, raw=${rawJson.ifBlank { "<empty>" }.take(500)}, " +
                "onlineMode=${resolved.mode}, modeOverride=$modeOverride, " +
                "effectiveMode=${effective.mode}, episodeInterval=${effective.episodeInterval}"
        )
        return resolved
    }

    /** 当前对播放器生效的配置；远端尚未就绪且无覆盖时返回安全默认 noPopup。 */
    fun current(): PlayerAutoClaimPopupConfig = _config.value

    /**
     * 设置并持久化外部模式覆盖。非 null 时优先于在线参数生效；传 null 清除持久化覆盖并立即恢复
     * 最新在线配置。覆盖只替换模式，`episodeInterval` 等在线字段仍持续拉取并沿用最新值。
     */
    fun setModeOverride(mode: PlayerAutoClaimPopupMode?) {
        val effective = synchronized(configLock) {
            modeOverride = mode
            overrideStore?.write(mode)
            publishEffectiveConfigLocked()
        }
        CoreLogger.d(
            "$LOG: mode override updated, key=$REMOTE_KEY, modeOverride=$mode, " +
                "effectiveMode=${effective.mode}, episodeInterval=${effective.episodeInterval}"
        )
    }

    private fun publishEffectiveConfigLocked(): PlayerAutoClaimPopupConfig {
        val effective = resolveEffectiveConfig(onlineConfig, modeOverride)
        _config.value = effective
        return effective
    }

    internal fun resolveEffectiveConfig(
        online: PlayerAutoClaimPopupConfig,
        overrideMode: PlayerAutoClaimPopupMode?,
    ): PlayerAutoClaimPopupConfig = overrideMode
        ?.let { online.copy(mode = it) }
        ?: online

    /** 缺失、非法 JSON、0 个或多个模式启用时，均回退 `noPopup`。 */
    internal fun parse(rawJson: String?): PlayerAutoClaimPopupConfig {
        if (rawJson.isNullOrBlank()) return PlayerAutoClaimPopupConfig.DEFAULT
        return runCatching {
            val root = JSONObject(rawJson)
            val noPopupEnabled = root.optJSONObject(NO_POPUP_KEY)
                ?.optBoolean(ENABLE_KEY, false) == true
            val episodeIntervalBlock = root.optJSONObject(EPISODE_INTERVAL_KEY)
            val episodeIntervalEnabled = episodeIntervalBlock
                ?.optBoolean(ENABLE_KEY, false) == true
            val ringCompleteEnabled = root.optJSONObject(RING_COMPLETE_KEY)
                ?.optBoolean(ENABLE_KEY, false) == true
            val rawEpisodeInterval = episodeIntervalBlock?.optLong(
                "episodeInterval",
                PlayerAutoClaimPopupConfig.DEFAULT_EPISODE_INTERVAL.toLong(),
            ) ?: PlayerAutoClaimPopupConfig.DEFAULT_EPISODE_INTERVAL.toLong()
            resolveModes(
                noPopupEnabled = noPopupEnabled,
                episodeIntervalEnabled = episodeIntervalEnabled,
                ringCompleteEnabled = ringCompleteEnabled,
                rawEpisodeInterval = rawEpisodeInterval,
            )
        }.getOrDefault(PlayerAutoClaimPopupConfig.DEFAULT)
    }

    /** 将 JSON 解码与业务校验拆开，便于稳定验证边界值。 */
    internal fun resolveModes(
        noPopupEnabled: Boolean,
        episodeIntervalEnabled: Boolean,
        ringCompleteEnabled: Boolean,
        rawEpisodeInterval: Long,
    ): PlayerAutoClaimPopupConfig {
        val enabledCount = listOf(
            noPopupEnabled,
            episodeIntervalEnabled,
            ringCompleteEnabled,
        ).count { it }
        if (enabledCount != 1) return PlayerAutoClaimPopupConfig.DEFAULT

        val mode = when {
            episodeIntervalEnabled -> PlayerAutoClaimPopupMode.EPISODE_INTERVAL
            ringCompleteEnabled -> PlayerAutoClaimPopupMode.RING_COMPLETE
            else -> PlayerAutoClaimPopupMode.DISABLED
        }
        val interval = rawEpisodeInterval
            .takeIf { it in 1L..PlayerAutoClaimPopupConfig.MAX_EPISODE_INTERVAL.toLong() }
            ?.toInt()
            ?: PlayerAutoClaimPopupConfig.DEFAULT_EPISODE_INTERVAL
        return PlayerAutoClaimPopupConfig(mode = mode, episodeInterval = interval)
    }
}
