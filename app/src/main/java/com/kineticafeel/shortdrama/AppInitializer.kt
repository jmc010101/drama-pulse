package com.kineticafeel.shortdrama

import android.app.Application
import com.android.common.bill.BillConfig
import com.android.common.bill.BillConfig.adLoadingDialogRenderer
import com.android.common.bill.BillConfig.admobFullScreenNativeRenderer
import com.android.common.bill.BillConfig.admobNativeRenderer
import com.android.common.bill.BillConfig.gamFullScreenNativeRenderer
import com.android.common.bill.BillConfig.gamNativeRenderer
import com.android.common.bill.BillConfig.pangleFullScreenNativeRenderer
import com.android.common.bill.BillConfig.pangleNativeRenderer
import com.android.common.bill.BillConfig.toponFullScreenNativeRenderer
import com.android.common.bill.BillConfig.toponNativeRenderer
import com.android.common.bill.ads.PreloadController
import com.android.common.bill.ads.bidding.AppOpenBiddingInitializer
import com.android.common.bill.ui.NativeAdStyle
import com.android.common.bill.ui.pangle.PangleNativeAdStyle
import com.android.common.bill.ui.topon.ToponNativeAdStyle
import com.kineticafeel.shortdrama.ad.renderer.DefaultAdLoadingDialogRenderer
import com.kineticafeel.shortdrama.ad.renderer.DefaultAdmobFullScreenNativeAdRenderer
import com.kineticafeel.shortdrama.ad.renderer.DefaultAdmobNativeAdRenderer
import com.kineticafeel.shortdrama.ad.renderer.DefaultGamFullScreenNativeAdRenderer
import com.kineticafeel.shortdrama.ad.renderer.DefaultGamNativeAdRenderer
import com.kineticafeel.shortdrama.ad.renderer.DefaultPangleFullScreenNativeAdRenderer
import com.kineticafeel.shortdrama.ad.renderer.DefaultPangleNativeAdRenderer
import com.kineticafeel.shortdrama.ad.renderer.DefaultToponFullScreenNativeAdRenderer
import com.kineticafeel.shortdrama.ad.renderer.DefaultToponNativeAdRenderer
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
    private var adsInitialized = false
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
            // 插页作为全局基础缓存始终预加载。
            // - 开屏：冷启动展示走 showAppOpenAd，其内部无缓存会当场现拉（7s 超时兜底），
            //   且预加载在开屏 await 之后才执行、赶不上当次展示，故不再单独预加载开屏。
            // - 原生：底部广告条按需现拉（首次现拉 + 曝光后 SDK 自动补下一条缓存），不启动预拉。
            // 用各平台的插页专用入口，绕开 preloadAll（其每平台 Internal 会同时拉原生+插页）。
            PreloadController.preloadAdmobInterstitial(application)
            PreloadController.preloadGamInterstitial(application)
            PreloadController.preloadPangleInterstitial(application)
            PreloadController.preloadTopOnInterstitial(application)

            // 剧集及播放器环形领取配置为激励时，同时预加载各已启用平台的激励广告。
            // Dev Tools 本地覆盖与实际展示逻辑保持一致：本地覆盖优先，否则读在线参数。
            val episodeAdType =
                EpisodeAdDebugSettings.getTypeOverride(application) ?: EpisodeAdConfig.resolve()
            if (episodeAdType == EpisodeAdType.REWARDED) {
                PreloadController.preloadAllRewarded(application)
            }
        }
    }

    private suspend fun ensureRemaxAdsInitialized(): Boolean = adsInitMutex.withLock {
        if (adsInitialized) {
            return@withLock true
        }

        AppOpenBiddingInitializer.initialize(application, R.mipmap.ic_launcher) {
            externallyInitialized = false
            enableAdTargetEvents = true
            googleMobileAds = BillConfig.GoogleMobileAdsConfig(BuildConfig.ADMOB_APPLICATION_ID)
            admob = BillConfig.AdmobConfig(
                splashId = BuildConfig.ADMOB_SPLASH_ID,
                bannerId = BuildConfig.ADMOB_BANNER_ID,
                interstitialId = BuildConfig.ADMOB_INTERSTITIAL_ID,
                nativeId = BuildConfig.ADMOB_NATIVE_ID,
                fullNativeId = BuildConfig.ADMOB_FULL_NATIVE_ID,
                rewardedId = BuildConfig.ADMOB_REWARDED_ID,
                nativeStyleStandard = NativeAdStyle(R.layout.layout_native_ads, "normal"),
                nativeStyleLarge = NativeAdStyle(R.layout.layout_native_ad_card, "card"),
            )
            gam = BillConfig.GamConfig(
                splashId = BuildConfig.GAM_SPLASH_ID,
                bannerId = BuildConfig.GAM_BANNER_ID,
                interstitialId = BuildConfig.GAM_INTERSTITIAL_ID,
                nativeId = BuildConfig.GAM_NATIVE_ID,
                fullNativeId = BuildConfig.GAM_FULL_NATIVE_ID,
                rewardedId = BuildConfig.GAM_REWARDED_ID,
                nativeStyleStandard = NativeAdStyle(R.layout.layout_native_ads, "normal"),
                nativeStyleLarge = NativeAdStyle(R.layout.layout_native_ad_card, "card"),
            )
            pangle = BillConfig.PangleConfig(
                applicationId = BuildConfig.PANGLE_APPLICATION_ID,
                splashId = BuildConfig.PANGLE_SPLASH_ID,
                bannerId = BuildConfig.PANGLE_BANNER_ID,
                interstitialId = BuildConfig.PANGLE_INTERSTITIAL_ID,
                nativeId = BuildConfig.PANGLE_NATIVE_ID,
                fullNativeId = BuildConfig.PANGLE_FULL_NATIVE_ID,
                rewardedId = BuildConfig.PANGLE_REWARDED_ID,
                nativeStyleStandard = PangleNativeAdStyle(R.layout.layout_pangle_native_ads),
                nativeStyleLarge = PangleNativeAdStyle(R.layout.layout_pangle_native_ads_large),
            )
            topon = BillConfig.ToponConfig(
                applicationId = BuildConfig.TOPON_APPLICATION_ID,
                appKey = BuildConfig.TOPON_APP_KEY,
                interstitialId = BuildConfig.TOPON_INTERSTITIAL_ID,
                rewardedId = BuildConfig.TOPON_REWARDED_ID,
                nativeId = BuildConfig.TOPON_NATIVE_ID,
                splashId = BuildConfig.TOPON_SPLASH_ID,
                fullNativeId = BuildConfig.TOPON_FULL_NATIVE_ID,
                bannerId = BuildConfig.TOPON_BANNER_ID,
                nativeStyleStandard = ToponNativeAdStyle(R.layout.layout_topon_native_ads, "normal", 72),
                nativeStyleLarge = ToponNativeAdStyle(R.layout.layout_topon_native_ads_large, "large", 146),
            )
            admobNativeRenderer = DefaultAdmobNativeAdRenderer()
            admobFullScreenNativeRenderer = DefaultAdmobFullScreenNativeAdRenderer()
            gamNativeRenderer = DefaultGamNativeAdRenderer()
            gamFullScreenNativeRenderer = DefaultGamFullScreenNativeAdRenderer()
            pangleNativeRenderer = DefaultPangleNativeAdRenderer()
            pangleFullScreenNativeRenderer = DefaultPangleFullScreenNativeAdRenderer()
            toponNativeRenderer = DefaultToponNativeAdRenderer()
            toponFullScreenNativeRenderer = DefaultToponFullScreenNativeAdRenderer()
            adLoadingDialogRenderer = DefaultAdLoadingDialogRenderer()

            // 真实用户广告收益逐曝光回调：value 为 USD（主单位），累加进广告收益账本
            // [AdRevenueStore]（micros 精度无损），供提现页特殊档位判定「收益是否覆盖该档金额」。
            onAdRevenue = { revenueAdData ->
                MmupAdReporter.onAdRevenue(revenueAdData)
                val usd = revenueAdData.revenue.value
                val currency = revenueAdData.revenue.currencyCode
                if (usd.isFinite() && usd >= 0.0 && currency.equals("USD", ignoreCase = true)) {
                    // SDK 回调已经是单次展示收益（即 eCPM / 1000），这里不能再次除以 1000。
                    payoutEventReporter.reportAdComplete(
                        value = usd,
                        adType = revenueAdData.adFormat,
                    )
                } else if (usd.isFinite() && usd >= 0.0) {
                    CoreLogger.w("PayoutEventReporter: skip non-USD ad revenue currency=$currency")
                }
                if (usd > 0) {
                    revenueScope.launch {
                        val total = AdRevenueStore.get(application).add(usd)
                        CoreLogger.d(
                            "AdRevenue +%.6f %s (%s/%s) -> total=%.6f".format(
                                usd,
                                revenueAdData.revenue.currencyCode,
                                revenueAdData.adRevenueNetwork,
                                revenueAdData.adFormat,
                                total,
                            )
                        )
                    }
                }
            }
            onAdClick = { data ->
                MmupAdReporter.onAdClick(data)
            }
        }

        adsInitialized = true
        true
    }
}
