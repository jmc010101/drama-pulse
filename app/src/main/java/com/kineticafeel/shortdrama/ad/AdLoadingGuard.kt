package com.kineticafeel.shortdrama.ad

import android.content.Context
import android.view.View
import androidx.annotation.MainThread
import com.android.common.bill.ui.dialog.ADLoadingDialog
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import net.corekit.core.log.CoreLogger

internal val fullscreenAdLoading = AdLoadingGuard(
    isShowing = { ADLoadingDialog.isShowing() },
    hide = { ADLoadingDialog.hide() },
)

/** Bill 的全屏广告共用一个 Loading。所有请求和渲染回调都在主线程执行。 */
internal class AdLoadingGuard(
    private val isShowing: () -> Boolean,
    private val hide: () -> Unit,
) {
    private var activeRequests = 0
    private val hosts = WeakHashMap<Context, Unit>()
    private var dialog: WeakReference<View>? = null

    @MainThread
    suspend fun <T> show(host: Context, log: String, request: suspend () -> T): T? {
        currentCoroutineContext().ensureActive()
        // 不接管请求开始前已存在的弹窗。重叠请求可能来自不同的 Activity。
        if (!isShowing()) {
            if (activeRequests == 0) hosts.clear()
            hosts[host] = Unit
            dialog = null
        }
        activeRequests++
        try {
            return request().also { currentCoroutineContext().ensureActive() }
        } catch (error: Exception) {
            if (error is CancellationException) {
                CoreLogger.d("$log result=cancelled type=${error.javaClass.simpleName}")
            } else {
                CoreLogger.w("$log result=exception type=${error.javaClass.simpleName}")
            }
            // 页面取消必须传递给调用方；仅 SDK 内部失败时，允许当前切集继续。
            currentCoroutineContext().ensureActive()
            return null
        } finally {
            activeRequests--
            if (activeRequests == 0) {
                // XPopup.show() 已标记 Showing 时窗口可能尚未挂载。提前 hide 会丢失 SDK 引用。
                if (isShowing()) {
                    dialog?.get()?.let { postDismiss(it) }
                } else {
                    hosts.clear()
                }
            }
        }
    }

    @MainThread
    fun onViewCreated(view: View, host: Context) {
        // SDK 在自己的全屏原生广告 Activity 里追加的插屏有独立的生命周期。
        if (host !in hosts) {
            dialog = null
            if (activeRequests == 0) hosts.clear()
            return
        }
        dialog = WeakReference(view)
        if (activeRequests == 0) postDismiss(view)
    }

    @MainThread
    fun onDestroy(view: View) {
        if (dialog?.get() === view) dialog = null
    }

    private fun postDismiss(view: View) {
        // 等 onViewCreated 返回后再关闭，避免打断 XPopup 初始化或误关下一次请求的弹窗。
        view.post {
            if (activeRequests == 0 && dialog?.get() === view && hosts.isNotEmpty()) {
                hosts.clear()
                if (isShowing()) hide()
            }
        }
    }
}
