package com.kineticafeel.shortdrama.ad

import android.app.Dialog
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ad.renderer.RemaxAdRenderers
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.remax.ads.AdDisplayListener
import com.remax.ads.AdErrorReason
import com.remax.ads.AdFailure
import com.remax.ads.AdFormat
import com.remax.ads.AdTarget
import com.remax.ads.ShowResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 全屏原生有平台和宿主两个关闭入口；首个终态结束本轮，曝光只触发一次追加插屏。 */
internal class FullscreenNativeListener : AdDisplayListener {
    private var displayed = false
    private val terminal = CompletableDeferred<AdResult<Unit>>()

    override fun onError(failure: AdFailure) {
        terminal.complete(AdResult.Failure(failure))
    }

    override fun onClose() {
        terminal.complete(AdResult.Success(Unit))
    }

    /** 仅宿主首次主动关闭补发关闭事件，平台关闭已有 SDK 埋点。 */
    fun closeByUser(adBound: Boolean = false): Boolean {
        // 旧版成功绑定素材后才能关闭记为成功。收益结算可能晚于绑定，不能只检查 onImpression。
        if (!adBound && !displayed) {
            onError(AdFailure.from(AdErrorReason.CLOSED_BEFORE_IMPRESSION))
            return false
        }
        return terminal.complete(AdResult.Success(Unit))
    }

    /** 先订阅再提交，兼容 show 返回会话 ID 之前同步到达的曝光。SDK onImpression 会等收益结算。 */
    suspend fun showAndAwait(
        platformImpressions: Flow<String>,
        show: () -> ShowResult,
        onSubmitted: (String) -> Unit = {},
        showInterstitial: suspend () -> Unit,
    ): AdResult<Unit> = coroutineScope {
        val session = CompletableDeferred<String>()
        val followUp = launch(start = CoroutineStart.UNDISPATCHED) {
            platformImpressions.first { it == session.await() }
            displayed = true
            delay(800L)
            if (terminal.isActive) showInterstitial()
        }
        try {
            when (val result = show()) {
                ShowResult.NoInventory -> AdResult.Failure(AdFailure.NoInventory())
                is ShowResult.Rejected -> AdResult.Failure(result.failure)
                is ShowResult.Submitted -> {
                    session.complete(result.sessionId)
                    onSubmitted(result.sessionId)
                    terminal.await()
                }
            }
        } finally {
            followUp.cancel()
        }
    }
}

/**
 * 由全屏入口在主线程调用。只消费预热完成的全屏原生，提交前无库存时交还原插屏流程。
 * 对话框拥有独立的关闭区域和广告容器，保留原生页在插屏下方，等待用户手动关闭。
 */
internal suspend fun showFullscreenNative(
    activity: FragmentActivity,
    position: String,
    requested: AdFormat,
    onLoaded: ((Boolean) -> Unit)? = null,
    onSubmit: () -> Unit = {},
): AdResult<Unit>? {
    val ads = RemaxAds.instance ?: return null
    val slot = ads.native(position)
    if (!slot.isReady()) return null

    val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar).apply {
        setCancelable(false)
        setContentView(R.layout.layout_fullscreen_native_dialog)
    }
    val container = requireNotNull(dialog.findViewById<FrameLayout>(R.id.fullscreen_native_container))
    val close = requireNotNull(dialog.findViewById<View>(R.id.fullscreen_native_close))
    close.contentDescription = activity.appLocalizedContext().getString(R.string.cd_close)
    val listener = FullscreenNativeListener()
    val observer = LifecycleEventObserver { _, event ->
        // 容器销毁时 SDK 可能只解绑，不保证回调 onClose，宿主必须结束本次挂起。
        if (event == Lifecycle.Event.ON_DESTROY) listener.onError(AdFailure.from(AdErrorReason.ACTIVITY_DESTROYED))
    }
    activity.lifecycle.addObserver(observer)
    try {
        dialog.show()
        dialog.window?.setLayout(MATCH_PARENT, MATCH_PARENT)
        val target = AdTarget.Native(activity, container, RemaxAdRenderers.fullscreen)
        // 全屏原生只比价缓存中实际就绪的候选。
        ads.startBidEvents(position, AdFormat.NATIVE, slot)?.finish(slot.peekBids())
        return listener.showAndAwait(
            platformImpressions = RemaxAds.inventory.platformImpressions,
            show = {
                trackAdRequest(position, requested) {
                    // 同步拒绝也已记录 ad_position，不再提交第二次展示。
                    slot.show(target, listener).also { onSubmit() }
                }
            },
            onSubmitted = { sessionId ->
                close.setOnClickListener {
                    if (listener.closeByUser(adBound = container.childCount > 0)) {
                        reportFullscreenNativeClose(sessionId)
                    }
                }
                onLoaded?.invoke(true)
            },
        ) {
            // 追加入口再次检查业务开关及宿主前台状态，禁止原生改道与追加开屏递归。
            if (dialog.isShowing) {
                showInterstitial(activity, position, ignoreFullNative = true, allowAppOpenFollowUp = false)
            }
        }
    } finally {
        activity.lifecycle.removeObserver(observer)
        ads.release(container)
        dialog.dismiss()
    }
}
