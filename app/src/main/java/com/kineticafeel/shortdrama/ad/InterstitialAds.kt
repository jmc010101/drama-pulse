package com.kineticafeel.shortdrama.ad

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import com.android.common.bill.ads.AdResult
import com.android.common.bill.ads.bidding.AdCacheStatusController
import com.android.common.bill.ads.config.AdType
import com.android.common.bill.ads.ext.AdShowExt
import com.kineticafeel.shortdrama.config.EpisodeAdConfig
import com.kineticafeel.shortdrama.config.EpisodeAdDebugSettings
import com.kineticafeel.shortdrama.config.EpisodeAdType
import java.util.concurrent.atomic.AtomicBoolean
import net.corekit.core.controller.AdSlotSwitchController
import net.corekit.core.log.CoreLogger

/**
 * 全 App 广告投放位（position）。与广告平台的收益归因 placement 一一对应，集中在此便于维护。
 */
object AdPositions {
    /** 开屏广告：冷启动闪屏期间 / 非冷启动回前台缓存命中时展示。 */
    const val APP_OPEN = "APP_OPEN"

    /** 新人、累计任务与现金池阶段奖励的插屏；宝箱和圆环必须实际展示插屏才能发奖。 */
    const val REWARD = "INT_REWARD"

    /** 任务页「看广告赚金币」的插屏广告位。插屏成功展示后发放基础金币。 */
    const val WATCH_ADS_EARN = "INT_WATCH_ADS_EARN"

    /** 「看广告赚金币」领奖弹窗的翻倍激励广告位。收到 SDK 奖励回调后追加与基础奖励等额的金币。 */
    const val WATCH_ADS_DOUBLE = "RV_WATCH_ADS_EARN_DOUBLE"

    /** 普通金币奖励翻倍，含到账弹窗和奖励记录入口。 */
    const val COIN_DOUBLE = "RV_Normal_ADS_EARN_DOUBLE"

    /** 金币兑换后，抽取转盘奖金前的激励广告。 */
    const val EXCHANGE_SPIN = "RV_COIN_ADS_EARN_DOUBLE"

    /**
     * 打开 / 切换剧集的全屏广告：首页开播、For You「观看完整版」、详情页点某一集、
     * 播放器内自动连播、播放器内手动切集（上下滑 / 剧集面板点选）。
     * 广告类型由 Firebase 参数 episode_ad_type 控制，position 保留 INT_EPISODE 便于收益归因连续。
     */
    const val EPISODE = "INT_EPISODE"

    /** For You 推荐流：每垂直滑动 3 个短剧触发展示。 */
    const val FOR_YOU_SWIPE = "INT_FOR_YOU_SWIPE"

    /** 每日签到：签到提醒弹框点「Check in now」后、执行签到逻辑前展示。 */
    const val CHECK_IN = "INT_CHECK_IN"

    /** 播放器直接返回首页：累计返回次数达到在线参数间隔时展示。 */
    const val PLAYBACK_BACK_HOME = "INT_PLAYBACK_BACK_HOME"

    /** 桌面卸载挽留：主页面和原因页的继续卸载按钮固定展示激励广告。 */
    const val UNINSTALL = "REWARDED_UNINSTALL"

    /** 主框架底栏：底部 Tab 导航栏正下方常驻的信息流原生广告条。 */
    const val MAIN_NATIVE = "NATIVE_MAIN"

    /** 播放器页：剧集入口条下方常驻的信息流原生广告条（30s 自动轮换）。 */
    const val PLAYER_NATIVE = "NATIVE_PLAYER"

}

/** Dev 工具里的全屏广告场景开关，默认开启。 */
object InterstitialAdDebugSwitches {
    private const val PREFS_NAME = "dev_interstitial_ad_switches"
    private const val KEY_AD_SLOT_SWITCH_EFFECTIVE = "ad_slot_switch_effective"
    private const val KEY_APP_OPEN_ENABLED = "app_open_enabled"
    private const val KEY_REWARD_ENABLED = "reward_enabled"
    private const val KEY_EPISODE_ENABLED = "episode_enabled"
    private const val KEY_FOR_YOU_SWIPE_ENABLED = "for_you_swipe_enabled"
    private const val KEY_CHECK_IN_ENABLED = "check_in_enabled"
    private const val KEY_PLAYBACK_BACK_HOME_ENABLED = "playback_back_home_enabled"
    private const val KEY_UNINSTALL_ENABLED = "uninstall_enabled"

    /** 是否执行 Core 下发的广告位开关；默认执行，关闭仅用于开发环境绕过在线广告位限制。 */
    fun isAdSlotSwitchEffective(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AD_SLOT_SWITCH_EFFECTIVE, true)

    fun setAdSlotSwitchEffective(context: Context, effective: Boolean) {
        prefs(context).edit().putBoolean(KEY_AD_SLOT_SWITCH_EFFECTIVE, effective).apply()
    }

    fun isAppOpenEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APP_OPEN_ENABLED, true)

    fun setAppOpenEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_APP_OPEN_ENABLED, enabled).apply()
    }

    fun isRewardEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REWARD_ENABLED, true)

    fun setRewardEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REWARD_ENABLED, enabled).apply()
    }

    fun isEpisodeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EPISODE_ENABLED, true)

    fun setEpisodeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EPISODE_ENABLED, enabled).apply()
    }

    fun isForYouSwipeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FOR_YOU_SWIPE_ENABLED, true)

    fun setForYouSwipeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FOR_YOU_SWIPE_ENABLED, enabled).apply()
    }

    fun isCheckInEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CHECK_IN_ENABLED, true)

    fun setCheckInEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CHECK_IN_ENABLED, enabled).apply()
    }

    fun isPlaybackBackHomeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PLAYBACK_BACK_HOME_ENABLED, true)

    fun setPlaybackBackHomeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PLAYBACK_BACK_HOME_ENABLED, enabled).apply()
    }

    fun isUninstallEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_UNINSTALL_ENABLED, true)

    fun setUninstallEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_UNINSTALL_ENABLED, enabled).apply()
    }

    fun isPositionEnabled(context: Context, position: String): Boolean = when (position) {
        AdPositions.APP_OPEN -> isAppOpenEnabled(context)
        AdPositions.REWARD -> isRewardEnabled(context)
        AdPositions.EPISODE -> isEpisodeEnabled(context)
        AdPositions.FOR_YOU_SWIPE -> isForYouSwipeEnabled(context)
        AdPositions.CHECK_IN -> isCheckInEnabled(context)
        AdPositions.PLAYBACK_BACK_HOME -> isPlaybackBackHomeEnabled(context)
        AdPositions.UNINSTALL -> isUninstallEnabled(context)
        else -> true
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

internal fun resolveAdSlotAllowed(
    adSlotSwitchEffective: Boolean,
    remoteSlotEnabled: Boolean,
): Boolean = !adSlotSwitchEffective || remoteSlotEnabled

/**
 * 全 App 广告位在线开关的统一判断入口。
 *
 * 开发工具关闭「在线广告位开关生效」后，只绕过 [AdSlotSwitchController]；本地场景开关、
 * SDK 频控及业务侧 enabled 仍由各展示入口继续判断。
 */
fun isAdSlotAllowed(context: Context, position: String): Boolean {
    val adSlotSwitchEffective = InterstitialAdDebugSwitches.isAdSlotSwitchEffective(context)
    if (!adSlotSwitchEffective) return true
    return resolveAdSlotAllowed(
        adSlotSwitchEffective = true,
        remoteSlotEnabled = AdSlotSwitchController.isEnabled(position),
    )
}

private const val AdDrivenBackgroundGraceMillis = 2_000L

private fun FragmentActivity.setAppOpenAdStatusBarHidden(hidden: Boolean) {
    val applyStatusBarVisibility = {
        if (!isFinishing && !isDestroyed) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (hidden) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
            } else {
                controller.show(WindowInsetsCompat.Type.statusBars())
            }
        }
    }

    if (Looper.myLooper() == Looper.getMainLooper()) {
        applyStatusBarVisibility()
    } else {
        runOnUiThread { applyStatusBarVisibility() }
    }
}

object AppOpenHotStartSuppression {
    private var otherFullscreenAdDepth = 0
    private var suppressUntilUptime = 0L
    private var suppressNextHotStartOnce = false

    /**
     * Requests that the next foreground transition skip its cached app-open ad.
     *
     * This is separate from the fullscreen-ad grace window: callers such as push-open routing
     * only need to suppress one foreground transition, not a time range.
     */
    @Synchronized
    fun suppressNextHotStart() {
        suppressNextHotStartOnce = true
    }

    /** Consumes a one-shot foreground suppression request. */
    @Synchronized
    fun consumeNextHotStartSuppression(): Boolean {
        val shouldSuppress = suppressNextHotStartOnce
        suppressNextHotStartOnce = false
        return shouldSuppress
    }

    @Synchronized
    fun beginOtherFullscreenAd() {
        otherFullscreenAdDepth++
        suppressUntilUptime = SystemClock.uptimeMillis() + AdDrivenBackgroundGraceMillis
    }

    @Synchronized
    fun endOtherFullscreenAd() {
        otherFullscreenAdDepth = (otherFullscreenAdDepth - 1).coerceAtLeast(0)
        suppressUntilUptime = SystemClock.uptimeMillis() + AdDrivenBackgroundGraceMillis
    }

    @Synchronized
    fun shouldSuppressHotStart(): Boolean =
        otherFullscreenAdDepth > 0 || SystemClock.uptimeMillis() <= suppressUntilUptime
}

/**
 * 全 App 统一的插页展示入口：挂起到广告关闭后返回（无填充 / 无 Activity / 加载失败则立即返回）。
 *
 * 展示失败不阻断导航 / 切集；调用方已取消时继续传递取消。
 * 新增插页场景一律走这里并复用 [AdPositions] 常量，避免散落的 [AdShowExt] 直调与硬编码 position。
 */
suspend fun showInterstitial(activity: FragmentActivity?, position: String): AdResult<Unit>? {
    activity ?: return null
    if (!isAdSlotAllowed(activity, position)) return null
    if (!InterstitialAdDebugSwitches.isPositionEnabled(activity, position)) return null
    AppOpenHotStartSuppression.beginOtherFullscreenAd()
    return try {
        fullscreenAdLoading.show(activity, "InterstitialAd: position=$position") {
            AdShowExt.showInterstitialAd(activity, position = position)
        }
    } finally {
        AppOpenHotStartSuppression.endOtherFullscreenAd()
    }
}

/**
 * 剧集入场 / 切集的统一全屏广告入口。关闭、未获得奖励或展示失败均不阻断业务。
 */
suspend fun showEpisodeAd(activity: FragmentActivity?): AdResult<Unit>? =
    showEpisodeAdReportingInterstitial(activity).result

internal data class EpisodeAdDisplay(val result: AdResult<Unit>?, val interstitialShown: Boolean)

internal suspend fun showEpisodeAdReportingInterstitial(
    activity: FragmentActivity?,
    ringRewardId: String? = null,
): EpisodeAdDisplay {
    val position = AdPositions.EPISODE
    val blocked = adSlotBlockReason(activity, position)
    if (activity == null || blocked != null) {
        if (ringRewardId != null) {
            CoreLogger.d("WalletAds: id=$ringRewardId position=$position result=skipped reason=$blocked")
        }
        return EpisodeAdDisplay(null, false)
    }
    // 剧集继续使用 Dev 覆盖或在线类型。圆环只复用本次切集确认展示的插屏。
    val override = EpisodeAdDebugSettings.getTypeOverride(activity)
    val adType = override ?: EpisodeAdConfig.resolve()
    if (ringRewardId != null) {
        CoreLogger.d("WalletAds: id=$ringRewardId position=$position type=$adType devOverride=${override != null}")
    }
    return when {
        adType == EpisodeAdType.REWARDED -> EpisodeAdDisplay(showRewarded(activity, position), false)
        ringRewardId == null -> EpisodeAdDisplay(showInterstitial(activity, position), false)
        else -> {
            val result = requestWalletInterstitial(activity, position, ringRewardId, requireInterstitial = true)
            EpisodeAdDisplay(result, result is AdResult.Success)
        }
    }
}

/** 进入 SDK 激励广告流程；是否同时与插页竞价由 SDK 内部配置决定。 */
suspend fun showRewarded(
    activity: FragmentActivity?,
    position: String,
): AdResult<Unit>? {
    activity ?: return null
    if (!isAdSlotAllowed(activity, position)) return null
    if (!InterstitialAdDebugSwitches.isPositionEnabled(activity, position)) return null
    AppOpenHotStartSuppression.beginOtherFullscreenAd()
    return try {
        fullscreenAdLoading.show(activity, "RewardedAd: position=$position") {
            AdShowExt.showRewardedAd(
                activity = activity,
                onRewardEarned = null,
                countdown = null,
                position = position,
            )
        }
    } finally {
        AppOpenHotStartSuppression.endOtherFullscreenAd()
    }
}

/** 宝箱、圆环和看广告赚金币要求插屏，关闭 SDK 的全屏原生广告替代。 */
internal suspend fun requestWalletInterstitial(
    activity: FragmentActivity?,
    position: String,
    id: String,
    requireInterstitial: Boolean,
): AdResult<Unit>? = showWalletAd(activity, position, id) {
    AdShowExt.showInterstitialAd(it, ignoreFullNative = requireInterstitial, position = position,
        allowAppOpenFollowUp = position != AdPositions.WATCH_ADS_EARN)
}

/** 翻倍和转盘各自指定广告位，结算前仍须收到 SDK 奖励回调。 */
internal suspend fun showWalletRewarded(
    activity: FragmentActivity?,
    id: String,
    position: String,
    request: suspend (FragmentActivity, String, () -> Unit) -> AdResult<Unit> = { host, slot, onRewardEarned ->
        AdShowExt.showRewardedAd(
            activity = host,
            onRewardEarned = onRewardEarned,
            countdown = null,
            competeWithInterstitial = false,
            position = slot,
        )
    },
): Boolean {
    val earned = AtomicBoolean(false)
    val result = showWalletAd(activity, position = position, id = id) {
        request(it, position) { earned.set(true) }
    }
    val rewardEarned = earned.get()
    CoreLogger.d("WalletAds: id=$id rewardEarned=$rewardEarned")
    return result is AdResult.Success && rewardEarned
}

private fun adSlotBlockReason(activity: FragmentActivity?, position: String): String? = when {
    activity == null || activity.isFinishing || activity.isDestroyed -> "activity_unavailable"
    !isAdSlotAllowed(activity, position) -> "remote_slot_disabled"
    !InterstitialAdDebugSwitches.isPositionEnabled(activity, position) -> "dev_placement_disabled"
    else -> null
}

private suspend fun showWalletAd(
    activity: FragmentActivity?,
    position: String,
    id: String,
    request: suspend (FragmentActivity) -> AdResult<Unit>,
): AdResult<Unit>? {
    val log = "WalletAds: id=$id position=$position"
    val blocked = adSlotBlockReason(activity, position)
    if (activity == null || blocked != null) {
        CoreLogger.d("$log result=skipped reason=$blocked")
        return null
    }
    CoreLogger.d("$log result=requested")
    AppOpenHotStartSuppression.beginOtherFullscreenAd()
    return try {
        fullscreenAdLoading.show(activity, log) { request(activity) }?.also { result ->
            when (result) {
                is AdResult.Success -> CoreLogger.d("$log result=shown")
                is AdResult.Failure -> CoreLogger.d("$log result=sdk_failure code=${result.error.code}")
            }
        }
    } finally {
        AppOpenHotStartSuppression.endOtherFullscreenAd()
    }
}

/**
 * 统一开屏广告展示入口。冷启动可参与与插页的 SDK 竞价；非冷启动回前台只消费已有开屏缓存，
 * 调用方传 [competeWithInterstitial] = false，避免和插页竞价。
 */
suspend fun showAppOpenAd(
    activity: FragmentActivity?,
    position: String = AdPositions.APP_OPEN,
    competeWithInterstitial: Boolean = true,
    onLoaded: ((Boolean) -> Unit)? = null,
): AdResult<Unit>? {
    activity ?: return null
    if (!isAdSlotAllowed(activity, position)) return null
    if (!InterstitialAdDebugSwitches.isPositionEnabled(activity, position)) return null
    var statusBarHiddenForAd = false
    val hideStatusBarOnLoaded: (Boolean) -> Unit = { isLoaded ->
        if (isLoaded && !statusBarHiddenForAd) {
            statusBarHiddenForAd = true
            activity.setAppOpenAdStatusBarHidden(hidden = true)
        }
        onLoaded?.invoke(isLoaded)
    }

    return try {
        fullscreenAdLoading.show(activity, "AppOpenAd: position=$position") {
            AdShowExt.showAppOpenAd(
                activity = activity,
                onLoaded = hideStatusBarOnLoaded,
                countdown = null,
                showLoading = false,
                competeWithInterstitial = competeWithInterstitial,
                position = position,
            )
        }
    } finally {
        if (statusBarHiddenForAd) {
            activity.setAppOpenAdStatusBarHidden(hidden = false)
        }
    }
}

/** 当前是否存在可直接展示的开屏广告缓存。 */
fun hasCachedAppOpenAd(): Boolean =
    runCatching { AdCacheStatusController.hasAvailableCache(AdType.APP_OPEN) }.getOrDefault(false)
