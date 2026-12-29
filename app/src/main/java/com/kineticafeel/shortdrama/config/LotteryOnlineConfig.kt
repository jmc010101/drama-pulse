package com.kineticafeel.shortdrama.config

import net.corekit.core.log.CoreLogger

/** 抽奖相关在线参数。 */
object LotteryOnlineConfig {

    private const val LOG = "LotteryOnlineConfig"

    /**
     * 中奖后 lotteryGated 档下一次提现的观看集数门槛。
     * Firebase 参数类型为 Number；0 表示豁免观看，正数表示所需集数，负数按 0 处理。
     * Application 启动拉取完成前使用默认值 5。
     */
    const val NEXT_WATCH_THRESHOLD_KEY = "lottery_next_watch_threshold"

    const val DEFAULT_NEXT_WATCH_THRESHOLD = 5

    @Volatile
    private var nextWatchThreshold: Int = DEFAULT_NEXT_WATCH_THRESHOLD

    /** 启动后读取 Firebase 已激活值并保存在内存。沿用旧版 Number 读取规则，缺省时返回 0。 */
    suspend fun refreshFromRemote(): Int {
        RemoteConfigCenter.awaitReady()
        val rawThreshold = RemoteConfigCenter.getLong(NEXT_WATCH_THRESHOLD_KEY)
        val resolvedThreshold = sanitizeNextWatchThreshold(rawThreshold)
        nextWatchThreshold = resolvedThreshold
        CoreLogger.d(
            "$LOG: config loaded, remoteKey=$NEXT_WATCH_THRESHOLD_KEY, " +
                "rawThreshold=$rawThreshold, resolvedThreshold=$resolvedThreshold"
        )
        return resolvedThreshold
    }

    /** 当前已缓存的观看门槛；启动拉取尚未完成时使用内置默认值 5。 */
    fun currentNextWatchThreshold(): Int = nextWatchThreshold

    internal fun sanitizeNextWatchThreshold(raw: Long): Int =
        raw.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}
