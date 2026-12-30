package com.kineticafeel.shortdrama.ad

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Window
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.airbnb.lottie.LottieAnimationView
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.remax.ads.AdBid
import com.remax.ads.AdDisplayListener
import com.remax.ads.AdEvent
import com.remax.ads.AdFailure
import com.remax.ads.AdFormat
import com.remax.ads.AdSlot
import com.remax.ads.AdTarget
import com.remax.ads.Event
import com.remax.ads.ReMax
import com.remax.ads.ShowResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.corekit.core.log.CoreLogger

/** 旧包内自然量、付费量均默认关闭追加及改道。线上开启时追加开屏优先于插屏改道。 */
internal data class FullscreenStrategy(
    val rewardedCompetes: Boolean = true,
    val appOpenInterval: Int = 0,
    val nativeInterval: Int = 0,
) {
    /** 冷启开屏按业务要求竞价，激励按当前渠道开关竞价，热启与追加开屏只选开屏。 */
    fun compete(format: AdFormat, competeOnOpen: Boolean, cacheOnly: Boolean): Boolean = !cacheOnly && when (format) {
        AdFormat.OPEN -> competeOnOpen
        AdFormat.REWARDED -> rewardedCompetes
        else -> false
    }

    /** 按实际曝光后的插屏总数判断，频控预留不参与计数。 */
    fun appendOpen(shown: Int): Boolean = appOpenInterval > 0 && shown > 0 && shown % appOpenInterval == 0

    /** 开屏或激励达到每日总限后只允许回退到插页，不再改为全屏原生。 */
    fun redirectToNative(shown: Int, frequencyFallback: Boolean = false): Boolean =
        !frequencyFallback && appOpenInterval <= 0 && nativeInterval > 0 && shown > 0 && shown % nativeInterval == 0
}

/** 混竞时跳过达限的插页。主形态达限时插页是单独回退请求，需独立检查并报告它的总限。 */
internal fun interstitialRoundEnabled(frequencyFallback: Boolean, interstitialCapped: Boolean): Boolean =
    frequencyFallback || !interstitialCapped

/** 一次展示从同一渠道快照读取策略，兼容旧激励参数的两种拼写。 */
private fun fullscreenStrategy(): FullscreenStrategy {
    val snapshot = RemaxAds.snapshot ?: return FullscreenStrategy()
    // 包内配置缺少节点时沿用旧资产的 0/0。线上渠道缺少节点由 AppAdConfigSource 补空对象，
    // 对象内缺少字段时沿用旧 AdStrategies 对应的 2/3 缺省值。
    val hasStrategies = snapshot.adConfigJson("ad_strategies") != null
    return FullscreenStrategy(
        rewardedCompetes = snapshot.adConfigBoolean("rewarded.compete_with_interstitial")
            ?: snapshot.adConfigBoolean("rewarded.competeWithInterstitial") ?: true,
        appOpenInterval = snapshot.adConfigInt("ad_strategies.app_open_after_interstitial")
            ?: if (hasStrategies) 2 else 0,
        nativeInterval = snapshot.adConfigInt("ad_strategies.fullscreen_native_after_interstitial")
            ?: if (hasStrategies) 3 else 0,
    )
}

/**
 * 只有已开始竞价、提交前中止的请求需要宿主补埋点。show 正常返回时标记提交，
 * 同步拒绝、已提交后取消以及改道到全屏原生的事件都由同一次 SDK 展示负责。
 */
internal suspend fun <T> withAdSubmission(
    position: String,
    format: AdFormat,
    report: (String, AdFormat, String) -> Unit = ::reportAbortedAdRequest,
    action: suspend (onSubmit: () -> Unit) -> T,
): T {
    var submitted = false
    var reason = "show_cancelled_before_submission"
    try {
        return action { submitted = true }
    } catch (error: Exception) {
        if (error !is CancellationException) reason = "show_exception"
        throw error
    } finally {
        if (!submitted) report(position, format, reason)
    }
}

// 对齐 ReMax 1.0.1-rc01 DisplaySession 的 REWARD_GRACE_AFTER_CLOSE_MS。
private const val REWARD_GRACE_AFTER_CLOSE_MS = 2_000L

/** 只在钱包激励位等待凭证。正常关闭和奖励可以乱序，业务回调最多一次，埋点仍由 EventSink 负责。 */
internal suspend fun awaitFullscreenDisplay(
    onLoaded: ((Boolean) -> Unit)? = null,
    onSubmitted: (String) -> Unit = {},
    onRewardEarned: (() -> Unit)? = null,
    show: (AdDisplayListener) -> ShowResult,
): AdResult<Unit> {
    val terminal = CompletableDeferred<AdResult<Unit>>()
    val reward = onRewardEarned?.let { CompletableDeferred<Unit>() }
    val result = show(object : AdDisplayListener {
        override fun onReward(label: String, amount: Int) {
            reward?.complete(Unit)
        }

        override fun onClose() {
            terminal.complete(AdResult.Success(Unit))
        }

        override fun onError(failure: AdFailure) {
            terminal.complete(AdResult.Failure(failure))
        }
    })
    if (result !is ShowResult.Submitted) {
        onLoaded?.invoke(false)
        val error = (result as? ShowResult.Rejected)?.failure ?: AdFailure.NoInventory()
        return AdResult.Failure(error)
    }
    return try {
        onSubmitted(result.sessionId)
        onLoaded?.invoke(true)
        val outcome = terminal.await()
        if (outcome is AdResult.Success && reward != null) {
            // 超时仍保留真实展示结果，showWalletRewarded 只在收到凭证时发奖。
            if (withTimeoutOrNull(REWARD_GRACE_AFTER_CLOSE_MS) { reward.await() } != null) {
                currentCoroutineContext().ensureActive()
                onRewardEarned()
            }
        }
        outcome
    } catch (error: Exception) {
        // 离开页面或宿主回调抛错时，释放已提交的展示。
        result.close()
        throw error
    }
}

/**
 * 混竞首选形态可能在曝光前顺延。仅在需要判断追加开屏时，订阅本次实际关闭形态。
 * 收益结算可能晚于关闭，不能等待 ad_impression，也不能把这里的事件再次上报。
 */
internal suspend fun observeMixedClose(
    events: Flow<AdEvent>,
    show: suspend ((String) -> Unit) -> AdResult<Unit>,
): Pair<AdResult<Unit>, AdFormat?> = coroutineScope {
    val session = CompletableDeferred<String>()
    // 先订阅，避免平台在 show 返回前同步关闭。SDK 的事件流不重放。
    val closed = async(start = CoroutineStart.UNDISPATCHED) {
        events.first { it.type == Event.CLOSE && it.attributes["session_id"] == session.await() }.format
    }
    try {
        val result = show { session.complete(it) }
        // 事件队列溢出时只跳过追加，不能阻塞已经正常关闭的业务。
        val actual = if (result is AdResult.Success) withTimeoutOrNull(100L) { closed.await() } else null
        result to actual
    } finally {
        closed.cancel()
    }
}

/** 复用包内加载动画及本地化文案，随本次请求释放，避免持有已销毁的 Activity。 */
private fun FragmentActivity.showAdLoading(): Dialog = Dialog(this).apply {
    requestWindowFeature(Window.FEATURE_NO_TITLE)
    window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    setCancelable(false)
    setContentView(R.layout.layout_ad_loading_content)
    findViewById<TextView>(R.id.tv_loading_text)?.text = context.appLocalizedContext().getString(R.string.tr_bill_ad_loading)
    show()
    // 宿主销毁时立刻撤窗，不能等待库存超时。
    val observer = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_DESTROY) dismiss()
    }
    setOnDismissListener { lifecycle.removeObserver(observer) }
    lifecycle.addObserver(observer)
}

private data class FullscreenBids(val winner: AdBid?, val failure: String?)

/** 从现场可用的库存中选优。仅普通插屏现拉成功后沿用原两秒倒计时。 */
private suspend fun ReMax.prepareFullscreen(
    activity: FragmentActivity,
    position: String,
    primary: AdSlot,
    secondary: AdSlot?,
    format: AdFormat,
    showLoading: Boolean,
    cacheOnly: Boolean,
): FullscreenBids {
    val primaryReady = primary.isReady()
    val primaryEvents = startBidEvents(position, format, primary)
    val secondaryEvents = secondary?.let { startBidEvents(position, AdFormat.INTERSTITIAL, it) }
    val loading = if (!cacheOnly && showLoading && !primaryReady) activity.showAdLoading() else null
    return withAdLoading(dismiss = {
        loading?.findViewById<LottieAnimationView>(R.id.lottie_loading)?.cancelAnimation()
        loading?.dismiss()
    }) {
        val pending = if (cacheOnly) emptySet() else awaitBidInventory(position, format, primary, secondary)
        primaryEvents?.closeWindow(pending)
        secondaryEvents?.closeWindow(pending)
        if (loading != null && format == AdFormat.INTERSTITIAL && primary.isReady()) {
            val text = loading.findViewById<TextView>(R.id.tv_loading_text)
            val localized = activity.appLocalizedContext()
            val label = localized.getString(R.string.tr_bill_ad_loading)
            for (seconds in 1 downTo 0) {
                text?.text = "$label $seconds"
                delay(1_000L)
            }
        }
        // 同一次非破坏性取价，同时供各形态竞价埋点和最终选优。无报价和同价时主形态在前。
        val bids = peekBids(listOfNotNull(primary, secondary))
        val failure = primaryEvents?.finish(bids)
        secondaryEvents?.finish(bids)
        // 首选报价只用于展示前改道判断，跨形态最终选择及顺延由 SDK 在一次 show 中执行。
        FullscreenBids(if (secondary == null) null else bids.firstOrNull(), failure.takeIf { bids.isEmpty() })
    }
}

/**
 * 全屏展示唯一 SDK 入口。业务开关和热启动保护由上游统一管理，此处在加载后复核宿主及在线开关。
 * 追加开屏使用原 position，禁止递归竞价，追加结果不改写本次插屏的成功状态。
 */
internal suspend fun showRemaxFullscreen(
    activity: FragmentActivity,
    position: String,
    format: AdFormat,
    competeOnOpen: Boolean = false,
    cacheOnly: Boolean = false,
    ignoreFullNative: Boolean = false,
    allowAppOpenFollowUp: Boolean = true,
    onRewardEarned: (() -> Unit)? = null,
    onLoaded: ((Boolean) -> Unit)? = null,
): AdResult<Unit>? = try {
    withContext(Dispatchers.Main.immediate) {
        val ads = RemaxAds.instance ?: return@withContext null
        val strategy = fullscreenStrategy()
        fun canShow() = !activity.isDestroyed && !activity.isFinishing &&
            !activity.isInPictureInPictureMode &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            isAdSlotAllowed(activity, position) &&
            InterstitialAdDebugSwitches.isPositionEnabled(activity, position)
        if (!canShow()) return@withContext null

        // 钱包翻倍、转盘必须使用激励位，不能被插页竞价、总控回退或全屏原生替代。
        val compete = onRewardEarned == null && strategy.compete(format, competeOnOpen, cacheOnly)
        val frequencyFallback = compete && dailyLimitReason(ads.frequencyStatus(format).total.blockers) != null

        // 普通插屏在请求前判断改道。跨形态竞价则只在插屏获胜时判断，保留原请求形态归因。
        suspend fun tryNative(onSubmit: () -> Unit = {}): AdResult<Unit>? {
            if (ignoreFullNative || strategy.appOpenInterval > 0 || strategy.nativeInterval <= 0) return null
            val count = ads.frequencyStatus(AdFormat.INTERSTITIAL).total.shows.used
            val native = ads.native(position)
            if (strategy.redirectToNative(count + 1, frequencyFallback)) native.load()
            if (!strategy.redirectToNative(count, frequencyFallback) || !native.isReady()) return null
            val requested = if (format == AdFormat.INTERSTITIAL) AdFormat.NATIVE else format
            return showFullscreenNative(activity, position, requested, onLoaded, onSubmit)
        }

        if (format == AdFormat.INTERSTITIAL) tryNative()?.let { return@withContext it }
        val requested = when (format) {
            AdFormat.OPEN -> ads.appOpen(position)
            AdFormat.INTERSTITIAL -> ads.interstitial(position)
            AdFormat.REWARDED -> ads.rewarded(position)
            else -> error("非法全屏广告形态 $format")
        }
        if (cacheOnly && !requested.isReady()) return@withContext null
        val interstitial = if (compete) {
            val blockers = ads.frequencyStatus(AdFormat.INTERSTITIAL).total.blockers
            if (interstitialRoundEnabled(frequencyFallback, dailyLimitReason(blockers) != null)) {
                ads.interstitial(position)
            } else null
        } else null
        // 总控回退复用入口归因，但只允许插页取价和展示，避免在等待期间重新选中主形态。
        val activeFormat = if (frequencyFallback) AdFormat.INTERSTITIAL else format
        val primary = if (frequencyFallback) checkNotNull(interstitial) else requested
        val competitor = if (frequencyFallback) null else interstitial
        val (result, actual) = withAdSubmission(position, format) { onSubmit ->
            if (frequencyFallback) ads.startBidEvents(position, format, requested)
            val bids = ads.prepareFullscreen(
                activity, position, primary, competitor, activeFormat,
                showLoading = format != AdFormat.OPEN || !competeOnOpen,
                cacheOnly = cacheOnly,
            )
            currentCoroutineContext().ensureActive()
            if (!canShow()) return@withAdSubmission null
            if (bids.winner?.format == AdFormat.INTERSTITIAL) {
                tryNative(onSubmit)?.let { return@withAdSubmission it to AdFormat.NATIVE }
            }

            suspend fun submit(onSubmitted: (String) -> Unit) = awaitFullscreenDisplay(
                onLoaded = onLoaded,
                onSubmitted = onSubmitted,
                onRewardEarned = onRewardEarned,
            ) { listener ->
                val target = AdTarget.Fullscreen(activity)
                val blockers = if (competitor == null) ads.frequencyStatus(activeFormat).total.blockers else emptySet()
                trackAdRequest(position, format, blockers, activeFormat, bids.failure) {
                    // 两个形态共用同一 position、一次 ad_position 和一个展示会话。
                    if (competitor != null) ads.show(listOf(primary, competitor), target, listener)
                    else primary.show(target, listener)
                }.also { onSubmit() }
            }
            if (competitor != null && allowAppOpenFollowUp && strategy.appOpenInterval > 0) {
                observeMixedClose(ads.events, ::submit)
            } else {
                submit {} to activeFormat
            }
        } ?: return@withContext null

        // 展示关闭时平台 Activity 可能尚未交还前台，短暂等待；已切后台或画中画则不追加。
        if (allowAppOpenFollowUp && actual == AdFormat.INTERSTITIAL && result is AdResult.Success &&
            strategy.appendOpen(ads.frequencyStatus(AdFormat.INTERSTITIAL).total.shows.used)
        ) {
            withTimeoutOrNull(1_500L) {
                activity.lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED || it == Lifecycle.State.DESTROYED }
            }
            if (canShow()) {
                showRemaxFullscreen(
                    activity, position, AdFormat.OPEN,
                    ignoreFullNative = true, allowAppOpenFollowUp = false,
                )
            }
        }
        result
    }
} catch (cancelled: CancellationException) {
    // 宿主协程被取消时停止导航；仅 SDK 内部取消则按无填充返回。
    currentCoroutineContext().ensureActive()
    null
} catch (error: Exception) {
    // SDK 抛出的异常不视为正常关闭或获得奖励。
    CoreLogger.w("ReMax: position=$position format=$format", error)
    null
}
