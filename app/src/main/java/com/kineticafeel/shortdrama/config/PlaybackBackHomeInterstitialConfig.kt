package com.kineticafeel.shortdrama.config

import net.corekit.core.log.CoreLogger

/** 播放器返回首页插屏广告的 Firebase Remote Config 约定。 */
object PlaybackBackHomeInterstitialConfig {

    private const val LOG = "PlaybackBackHomeInterstitial"

    const val REMOTE_KEY = "interstitial_home_return_interval"
    const val DEFAULT_INTERVAL = 2

    @Volatile
    private var interval: Int = DEFAULT_INTERVAL

    /**
     * Application 启动时等待 Remote Config 就绪并缓存间隔。0 表示关闭广告，
     * 正整数表示触发间隔；缺失、读取失败或非法值回退 2。
     */
    suspend fun refreshFromRemote(): Int {
        RemoteConfigCenter.awaitReady()
        // 使用字符串读取以区分「明确配置 0」与「缺失 / 读取失败返回空字符串」。
        val rawInterval = RemoteConfigCenter.getString(REMOTE_KEY)
        val resolvedInterval = sanitizeInterval(rawInterval.trim().toLongOrNull())
        interval = resolvedInterval
        CoreLogger.d(
            "$LOG: config loaded, remoteKey=$REMOTE_KEY, rawInterval=$rawInterval, " +
                "resolvedInterval=$resolvedInterval"
        )
        return resolvedInterval
    }

    /** 功能侧读取 Application 启动阶段缓存的间隔；远端尚未就绪时使用内置默认值。 */
    fun currentInterval(): Int = interval

    internal fun sanitizeInterval(raw: Long?): Int = when {
        raw == 0L -> 0
        raw != null && raw in 1L..Int.MAX_VALUE.toLong() -> raw.toInt()
        else -> DEFAULT_INTERVAL
    }

    internal fun shouldTrigger(returnCount: Long, interval: Int): Boolean =
        returnCount > 0L && interval > 0 && returnCount % interval.toLong() == 0L
}
