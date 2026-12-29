package com.kineticafeel.shortdrama.config

import android.content.Context
import android.content.SharedPreferences
import com.kineticafeel.shortdrama.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.corekit.core.log.CoreLogger

object CoinEconomyConfigManager {
    private const val LOG = "CoinEconomyConfig"
    private const val CACHE = "coin_economy_config_cache"
    private const val OVERRIDES = "validated_overrides"
    private const val REWARD_ASSETS = "reward"

    private val lock = Any()
    private var resolver: CoinEconomyConfigResolver? = null
    private var preferences: SharedPreferences? = null
    private val _config = MutableStateFlow<CoinEconomyConfig?>(null)
    val config: StateFlow<CoinEconomyConfig?> = _config.asStateFlow()

    /** 获取当前生效快照。发奖或兑换开始后持有该快照，避免远端刷新改变进行中的金额。 */
    fun current(): CoinEconomyConfig? = config.value

    /** 首帧使用包内配置和上次验证过的覆盖值，启动不等待网络。 */
    fun initialize(context: Context) {
        synchronized(lock) {
            if (resolver != null) return
            val prepared = runCatching {
                val parsed = CoinEconomyConfigResolver(
                    bundledJson = context.readRewardAsset("coin_economy_config.json"),
                    rewardJson = context.readRewardAsset("reward_config.json"),
                )
                val prefs = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
                Triple(parsed, prefs, parsed.resolve(cached = prefs.getString(OVERRIDES, null)))
            }.getOrElse {
                CoreLogger.e("$LOG: bundled configuration unavailable", it)
                return
            }
            val (parsed, prefs, resolved) = prepared
            resolver = parsed
            preferences = prefs
            publish(resolved, stage = "startup")
        }
    }

    suspend fun refreshFromRemote() {
        RemoteConfigCenter.awaitReady()
        val keys = CoinEconomyConfigKeys.remoteKeys + AppMarket.entries
            .filter { it != AppMarket.DEFAULT }
            .flatMap { market ->
                listOf(
                    "${CoinEconomyConfigKeys.INTERACTIVE_URL_PREFIX}${market.key}",
                    "${CoinEconomyConfigKeys.INTERACTIVE_ECPM_PREFIX}${market.key}",
                )
            }
        // 缺省字段交给业务缓存兜底。显式空 OkSpin 链接关闭对应市场的入口。
        val remote = keys.mapNotNull { key ->
            RemoteConfigCenter.getRemoteString(key)?.let { key to it }
        }.toMap()
        synchronized(lock) {
            val parsed = resolver ?: return
            val prefs = preferences ?: return
            val cached = prefs.getString(OVERRIDES, null)
            val resolved = parsed.resolve(cached, remote)
            if (cached != resolved.cacheJson) {
                // 启动拉取在 IO 线程完成。逐字段校验后的覆盖值先落盘，供下次离线启动使用。
                val saved = prefs.edit().putString(OVERRIDES, resolved.cacheJson).commit()
                if (saved) {
                    CoreLogger.d(
                        "$LOG: overrides cached remoteFields=${resolved.appliedKeys.size} " +
                            "retainedFields=${resolved.cachedKeys.size}",
                    )
                } else {
                    CoreLogger.w("$LOG: failed to persist validated overrides")
                }
            }
            publish(resolved, stage = "firebase")
        }
    }

    private fun publish(resolved: CoinEconomyConfigResolution, stage: String) {
        if (resolved.rejectedKeys.isNotEmpty()) {
            CoreLogger.w("$LOG: stage=$stage rejectedKeys=${resolved.rejectedKeys}, using valid fallback values")
        }
        val effective = resolved.config
        _config.value = effective
        CoreLogger.d(
            "$LOG: config published stage=$stage remoteKeys=${resolved.appliedKeys} " +
                "cachedKeys=${resolved.cachedKeys} remainingFields=bundled",
        )
        if (!BuildConfig.SHOW_LOG) return
        // 仅在发布时记录生效参数。OkSpin 只记录链接是否可用，厂商链接及参数不输出。
        val market = AppMarket.current().key
        val rewards = effective.rewards
        CoreLogger.d(
            "$LOG: rewards box=${rewards.box} ring=${rewards.watchRing} welcome=${rewards.welcome} " +
                "notifications=${rewards.pushPermission} floating=${rewards.floatingPermission} " +
                "rewardedAd=${rewards.rewardedAd} checkIn=${rewards.checkIn} " +
                "boxDailyLimit=${effective.chestDailyLimit} boxCooldownMs=${effective.chestCooldownMillis} " +
                "ringDurationMs=${effective.watchRingDurationMillis} doublingEnabled=${effective.doublingEnabled}",
        )
        CoreLogger.d(
            "$LOG: task coin amounts totalDrama=${rewards.totalDrama} unlockDrama=${rewards.unlockDrama} " +
                "boxReward=${rewards.boxReward} targets=reward/daily_tasks_config.json",
        )
        CoreLogger.d(
            "$LOG: exchange market=$market minimumCoins=${effective.exchange.minimumCoins} " +
                "step=${effective.exchange.step} ecpmUsd=${effective.exchange.ecpm(market)} " +
                "shareRatio=${effective.exchange.shareRatio} spinEnabled=${effective.spin.enabled} " +
                "spinPrizes=${effective.spin.prizes(market)} spinDailyLimit=${effective.spin.dailyLimit}",
        )
        CoreLogger.d(
            "$LOG: cash pool market=$market enabled=${effective.cashPool.enabled} " +
                "poolAmount=${effective.cashPool.poolAmount(market)} startsOn=${effective.cashPool.startsOn} " +
                "periodDays=${effective.cashPool.periodDays} " +
                "qualifyingEpisodes=${effective.cashPool.qualifyingEpisodes} " +
                "initialMultiplier=${effective.cashPool.initialMultiplier}",
        )
        CoreLogger.d("$LOG: cash pool tasks=${effective.cashPool.tasks} ranges=${effective.cashPool.participantRanges}")
        CoreLogger.d(
            "$LOG: OkSpin market=$market enabled=${effective.interactiveAd.enabled} " +
                "hasLink=${effective.interactiveAd.url(market) != null} ecpmUsd=${effective.interactiveAd.ecpm(market)} " +
                "rewardCoins=${effective.interactiveAd.rewardCoins} minPlayMs=${effective.interactiveAd.minimumPlayMillis} " +
                "dailyLimit=${effective.interactiveAd.dailyLimit}",
        )
    }

    private fun Context.readRewardAsset(name: String): String =
        assets.open("$REWARD_ASSETS/$name").bufferedReader().use { it.readText() }
}
