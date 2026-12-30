package com.kineticafeel.shortdrama

import android.app.Application
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.InterstitialAdDebugSwitches
import com.kineticafeel.shortdrama.ad.RemaxAdEvents
import com.kineticafeel.shortdrama.ad.RemaxAds
import kotlinx.coroutines.CancellationException
import net.corekit.core.ads.RevenueAdData
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.EpisodeAdConfig
import com.kineticafeel.shortdrama.config.EpisodeAdDebugSettings
import com.kineticafeel.shortdrama.config.EpisodeAdType
import com.kineticafeel.shortdrama.config.LotteryOnlineConfig
import com.kineticafeel.shortdrama.config.PlaybackBackHomeInterstitialConfig
import com.kineticafeel.shortdrama.config.PlayerAutoClaimPopupOnlineConfig
import com.kineticafeel.shortdrama.config.RemoteConfigCenter
import com.kineticafeel.shortdrama.config.UninstallOnlineConfig
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.WithdrawNoticeConfig
import com.kineticafeel.shortdrama.data.economy.AdRevenueStore
import com.kineticafeel.shortdrama.mmup.MmupAdReporter
import com.kineticafeel.shortdrama.pushintegration.ReelPerksPushIntegration
import com.kineticafeel.shortdrama.ui.screens.withdraw.PayoutEventReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.corekit.core.log.CoreLogger
import com.kineticafeel.shortdrama.config.ResidentNotificationConfig
import com.kineticafeel.shortdrama.config.ColdSplashConfig
import com.kineticafeel.shortdrama.config.FloatingRemindersConfig
import com.kineticafeel.shortdrama.pushintegration.ResidentProgressNotifications

class AppInitializer(
    private val application: Application,
) {
    private val adsInitMutex = Mutex()
    private var adsPreloaded = false
    private val configScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 广告收益入账作用域：onAdRevenue 回调在 SDK 线程触发，Room 写入切到 IO，不阻塞回调。 */
    private val revenueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val payoutEventReporter by lazy { PayoutEventReporter.get(application) }

    /** 预拉全部在线参数（Firebase Remote Config）。启动时调用一次，幂等、不阻塞。 */
    fun initializeRemoteConfig() {
        PlayerAutoClaimPopupOnlineConfig.initialize(application)
        ResidentNotificationConfig.initialize(application)
        ColdSplashConfig.initialize(application)
        FloatingRemindersConfig.initialize()
        CoinEconomyConfigManager.initialize(application)
        RemoteConfigCenter.initialize()
        configScope.launch {
            runCatching { CoinEconomyConfigManager.refreshFromRemote() }
                .onFailure { CoreLogger.w("CoinEconomyConfig: application init refresh failed", it) }
        }
        configScope.launch {
            runCatching { ColdSplashConfig.refreshFromRemote() }
                .onFailure { CoreLogger.w("ColdSplashConfig: application init refresh failed", it) }
        }
        configScope.launch {
            runCatching { FloatingRemindersConfig.refreshFromRemote() }
                .onFailure { CoreLogger.w("FloatingRemindersConfig: 应用初始化时刷新在线配置失败", it) }
        }
        configScope.launch {
            ResidentNotificationConfig.refreshFromRemote()
        }
        configScope.launch {
            runCatching { WithdrawConfigManager.refreshFromRemote(application) }
        }
        configScope.launch {
            CoreLogger.d(
                "WithdrawNoticeConfig: application init refresh start, " +
                    "key=${WithdrawNoticeConfig.REWARD_HINT_ENABLED_KEY}"
            )
            runCatching { WithdrawNoticeConfig.refreshFromRemote() }
                .onFailure { error ->
                    CoreLogger.w(
                        "WithdrawNoticeConfig: application init refresh failed, " +
                            "key=${WithdrawNoticeConfig.REWARD_HINT_ENABLED_KEY}, " +
                            "fallback=${WithdrawNoticeConfig.DEFAULT_REWARD_HINT_ENABLED}",
                        error,
                    )
                }
        }
        configScope.launch {
            runCatching { PlaybackBackHomeInterstitialConfig.refreshFromRemote() }
        }
        configScope.launch {
            runCatching { UninstallOnlineConfig.refreshFromRemote() }
                .onFailure { error ->
                    CoreLogger.w(
                        "UninstallOnlineConfig: application init refresh failed, " +
                            "key=${UninstallOnlineConfig.EPISODE_THRESHOLD_KEY}, " +
                            "fallback=${UninstallOnlineConfig.DEFAULT_EPISODE_THRESHOLD}",
                        error,
                    )
                }
        }
        configScope.launch {
            runCatching { LotteryOnlineConfig.refreshFromRemote() }
                .onFailure { error ->
                    CoreLogger.w(
                        "LotteryOnlineConfig: application init refresh failed, " +
                            "key=${LotteryOnlineConfig.NEXT_WATCH_THRESHOLD_KEY}, " +
                            "fallback=${LotteryOnlineConfig.DEFAULT_NEXT_WATCH_THRESHOLD}",
                        error,
                    )
                }
        }
        configScope.launch {
            CoreLogger.d(
                "PlayerAutoClaimPopupConfig: application init refresh start, " +
                    "key=${PlayerAutoClaimPopupOnlineConfig.REMOTE_KEY}"
            )
            runCatching { PlayerAutoClaimPopupOnlineConfig.refreshFromRemote() }
                .onFailure { error ->
                    CoreLogger.w(
                        "PlayerAutoClaimPopupConfig: application init refresh failed, " +
                            "key=${PlayerAutoClaimPopupOnlineConfig.REMOTE_KEY}, " +
                            "fallback=noPopup",
                        error
                    )
                }
        }
    }

    fun initializePush() {
        try {
            ReelPerksPushIntegration.install(application)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            CoreLogger.w("CashDramaPush: initialization failed; push unavailable for this process", error)
        }
        try {
            ResidentProgressNotifications.install(application)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            CoreLogger.w("ResidentNotification: initialization failed", error)
        }
    }

    suspend fun initializeAds() {
        ensureRemaxAdsInitialized()
    }

    suspend fun awaitAdsInitialized(): Boolean =
        ensureRemaxAdsInitialized()

    suspend fun preloadAllAds() {
        if (!ensureRemaxAdsInitialized()) {
            return
        }

        val shouldPreload = adsInitMutex.withLock {
            if (adsPreloaded) {
                false
            } else {
                adsPreloaded = true
                true
            }
        }
        if (shouldPreload) {
            // 同平台、形态和单元的库存跨位置复用。开屏已在启动流程处理，原生和横幅按需拉取。
            RemaxAds.preloadInterstitial(application)
            val episodeAdType =
                EpisodeAdDebugSettings.getTypeOverride(application) ?: EpisodeAdConfig.resolve()
            if (episodeAdType == EpisodeAdType.REWARDED) {
                RemaxAds.preloadRewarded(listOf(AdPositions.EPISODE, AdPositions.REWARD).filter {
                    InterstitialAdDebugSwitches.isPositionEnabled(application, it)
                })
            }
        }
    }

    /** 启动任务与开屏等待共用一把锁；只有成功创建 SDK 才对外提供实例，失败允许下次重试。 */
    private suspend fun ensureRemaxAdsInitialized(): Boolean = adsInitMutex.withLock {
        if (RemaxAds.instance != null) return@withLock true
        try {
            RemaxAds.initialize(application, configScope, RemaxAdEvents(application, ::onAdRevenue, MmupAdReporter::onAdClick))
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            CoreLogger.w("ReMax 初始化失败，跳过本次广告", error)
            false
        }
    }

    private fun onAdRevenue(data: RevenueAdData) {
        MmupAdReporter.onAdRevenue(data)
        settleAdRevenue(data, payoutEventReporter::reportAdComplete) { amount ->
            revenueScope.launch {
                val total = AdRevenueStore.get(application).add(amount)
                CoreLogger.d(
                    "AdRevenue +%.6f %s (%s/%s) -> total=%.6f".format(
                        amount, data.revenue.currencyCode, data.adRevenueNetwork, data.adFormat, total,
                    )
                )
            }
        }
    }
}

/** EventSink 已按会话去重。金额是单次曝光的主币种值，只有账本内部才转换为 micros。 */
internal fun settleAdRevenue(
    data: RevenueAdData,
    reportAdComplete: (Double, String) -> Unit,
    addToLedger: (Double) -> Unit,
) {
    val amount = data.revenue.value
    val currency = data.revenue.currencyCode
    if (!amount.isFinite() || amount < 0.0) return
    try {
        if (currency.equals("USD", ignoreCase = true)) {
            reportAdComplete(amount, data.adFormat)
        } else {
            CoreLogger.w("PayoutEventReporter: skip non-USD ad revenue currency=$currency")
        }
    } finally {
        // 沿用旧版正值入账规则。出款队列异常不能导致已经结算的曝光丢账。
        if (amount > 0) addToLedger(amount)
    }
}
