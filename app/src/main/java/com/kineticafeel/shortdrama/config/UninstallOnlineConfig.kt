package com.kineticafeel.shortdrama.config

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.corekit.core.log.CoreLogger

/** 桌面卸载挽留入口的 Firebase Remote Config 约定。 */
object UninstallOnlineConfig {
    private const val LOG = "UninstallOnlineConfig"

    const val EPISODE_THRESHOLD_KEY = "uninstall_privilege_episode_threshold"
    const val DEFAULT_EPISODE_THRESHOLD = 3

    private val _episodeThreshold = MutableStateFlow(DEFAULT_EPISODE_THRESHOLD)
    val episodeThreshold: StateFlow<Int> = _episodeThreshold.asStateFlow()

    /** Application 启动时读取并缓存 n 集；页面只观察缓存，不重复发起远端请求。 */
    suspend fun refreshFromRemote(): Int {
        RemoteConfigCenter.awaitReady()
        val raw = RemoteConfigCenter.getLong(EPISODE_THRESHOLD_KEY)
        val resolved = sanitizeEpisodeThreshold(raw)
        _episodeThreshold.value = resolved
        CoreLogger.d(
            "$LOG: config loaded, remoteKey=$EPISODE_THRESHOLD_KEY, " +
                "rawEpisodes=$raw, resolvedEpisodes=$resolved"
        )
        return resolved
    }

    fun currentEpisodeThreshold(): Int = _episodeThreshold.value

    internal fun sanitizeEpisodeThreshold(raw: Long): Int =
        raw.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
            ?.toInt()
            ?: DEFAULT_EPISODE_THRESHOLD
}
