package com.kineticafeel.shortdrama.ui.screens.tasks

import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.OkSpinRepository
import com.kineticafeel.shortdrama.data.economy.OkSpinSession
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.components.walletCoinNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
internal fun OkSpinWebScreen(session: OkSpinSession, onReturn: (OkSpinSession) -> Unit) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val market = LocalCurrencyController.current.market
    val config by CoinEconomyConfigManager.config.collectAsState()
    val available =
        market.key == session.market.key && config?.interactiveAd?.ecpm(session.market.key) != null
    var loaded by remember(session) { mutableStateOf(false) }
    var failed by remember(session) { mutableStateOf(false) }
    var returning by remember(session) { mutableStateOf(false) }
    var checkingExit by remember(session) { mutableStateOf(false) }
    var exitReminderSeconds by remember(session) { mutableStateOf<Long?>(null) }
    var timerVisible by remember(session) { mutableStateOf(false) }
    var webView by remember(session) { mutableStateOf<WebView?>(null) }
    val listLoad = remember(session) { OkSpinListLoad(session::onListLoaded) }
    var listHistoryEntry by remember(session) { mutableStateOf<OkSpinListHistoryEntry?>(null) }
    var restoringList by remember(session) { mutableStateOf(false) }
    var lastRequestedOrigin by remember(session) { mutableStateOf("unavailable") }

    fun isActiveWebView(view: WebView): Boolean = !returning && webView === view

    fun logNavigation(message: String) {
        CoreLogger.d("OkSpin: $message adSessionId=${session.id}")
    }

    fun loadList(view: WebView, source: String) {
        // HTTP 错误可能先于 onPageStarted 到达，只在主动加载时清除失败状态。
        failed = false
        listLoad.start()
        lastRequestedOrigin = session.url.okSpinOriginForLog()
        logNavigation("list load requested source=$source origin=$lastRequestedOrigin")
        view.loadUrl(session.url)
    }

    fun setLoaded(value: Boolean) {
        if (returning) return
        if (loaded != value) CoreLogger.d("OkSpin: page load adSessionId=${session.id} loaded=$value")
        loaded = value
    }

    fun setTimerVisible(value: Boolean) {
        val visible = value && !returning && !checkingExit && exitReminderSeconds == null
        if (timerVisible == visible) return
        timerVisible = visible
        session.timer.setVisible(visible)
        CoreLogger.d("OkSpin: visibility adSessionId=${session.id} visible=$visible elapsedMillis=${session.timer.elapsedMillis()}")
    }

    fun syncTimerVisibility() {
        val foreground = hostView.hasWindowFocus() && hostView.isShown &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        setTimerVisible(foreground)
        if (foreground && listHistoryEntry == null && loaded) session.timer.onListOpened()
    }

    fun returnToApp() {
        if (returning) return
        returning = true
        setTimerVisible(false)
        onReturn(session)
    }

    fun requestReturn() {
        if (returning || checkingExit || exitReminderSeconds != null) return
        setTimerVisible(false)
        val remaining = session.timer.remainingSeconds(session.minimumPlayMillis)
        if (!session.timer.everLoaded || remaining == 0L) {
            returnToApp()
            return
        }

        checkingExit = true
        scope.launch {
            try {
                val hasRewardQuota = OkSpinRepository.get(context).hasRewardQuota(session)
                if (!returning) {
                    if (hasRewardQuota) {
                        logNavigation("exit reminder shown remainingSeconds=$remaining")
                        exitReminderSeconds = remaining
                    } else {
                        returnToApp()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CoreLogger.w(
                    "OkSpin: failed to check reward quota adSessionId=${session.id}",
                    error
                )
                returnToApp()
            } finally {
                checkingExit = false
            }
        }
    }

    fun continuePlaying() {
        logNavigation("exit reminder dismissed")
        exitReminderSeconds = null
        syncTimerVisibility()
    }

    fun returnToList(view: WebView, entry: OkSpinListHistoryEntry, source: String) {
        restoringList = true
        listHistoryEntry = null
        val history = view.copyBackForwardList()
        val savedUrl = if (entry.index in 0 until history.size) history.getItemAtIndex(entry.index)?.url else null
        val offset = entry.backOffset(history.currentIndex, savedUrl)
        lastRequestedOrigin = entry.url.okSpinOriginForLog()
        if (offset != null && view.canGoBackOrForward(offset)) {
            logNavigation("return to list source=$source method=history offset=$offset origin=$lastRequestedOrigin")
            view.goBackOrForward(offset)
        } else {
            logNavigation("return to list source=$source method=reload origin=$lastRequestedOrigin")
            setLoaded(false)
            view.loadUrl(entry.url)
        }
    }

    fun back(source: String) {
        val entry = listHistoryEntry
        val view = webView
        if (entry != null && view != null) returnToList(view, entry, source) else requestReturn()
    }

    fun showUnavailableLink() {
        Toast.makeText(
            context,
            context.appLocalizedContext().getString(R.string.reward_okspin_link_unavailable),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun handleWebAction(view: WebView, rawUrl: String): Boolean {
        val action = parseOkSpinWebAction(rawUrl) ?: return false
        if (restoringList || checkingExit || exitReminderSeconds != null) {
            val command = if (action == OkSpinWebAction.Close) "close" else "browser"
            logNavigation("native://$command ignored reason=transition_in_progress")
            return true
        }
        when (action) {
            is OkSpinWebAction.OpenLanding -> {
                if (listHistoryEntry == null) {
                    val history = view.copyBackForwardList()
                    val listUrl = history.currentItem?.url?.takeIf { it.toHttpUrlOrNull()?.isOkSpinListUrl() == true }
                    if (listUrl == null) {
                        logNavigation("native://browser rejected reason=list_history_unavailable")
                        showUnavailableLink()
                        return true
                    }
                    listHistoryEntry = OkSpinListHistoryEntry(history.currentIndex, listUrl)
                    listLoad.cancel()
                }
                val target = action.url.toString()
                lastRequestedOrigin = target.okSpinOriginForLog()
                logNavigation("native://browser landing load requested origin=$lastRequestedOrigin")
                view.loadUrl(target)
            }
            OkSpinWebAction.Close -> {
                val page = if (listHistoryEntry != null) "landing" else "list"
                logNavigation("native://close received page=$page origin=${view.url.okSpinOriginForLog()}")
                back("native_close")
            }
            OkSpinWebAction.InvalidLink -> {
                logNavigation("native://browser rejected reason=invalid_link")
                showUnavailableLink()
            }
        }
        return true
    }

    LaunchedEffect(available) { if (!available) returnToApp() }
    BackHandler(enabled = !returning) { back("system_back") }
    if (!available) return
    LaunchedEffect(loaded, listHistoryEntry) { syncTimerVisibility() }
    DisposableEffect(hostView, lifecycle, session) {
        // 会话共用窗口焦点，列表与落地页切换时继续累计前台时长。
        val focusListener =
            android.view.ViewTreeObserver.OnWindowFocusChangeListener { syncTimerVisibility() }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webView?.onResume()
                Lifecycle.Event.ON_PAUSE -> webView?.onPause()
                else -> Unit
            }
            syncTimerVisibility()
        }
        val focusObserver = hostView.viewTreeObserver
        focusObserver.addOnWindowFocusChangeListener(focusListener)
        lifecycle.addObserver(observer)
        syncTimerVisibility()
        onDispose {
            lifecycle.removeObserver(observer)
            // 视图挂载时，系统可能把监听器迁移到窗口的观察器。
            (focusObserver.takeIf { it.isAlive } ?: hostView.viewTreeObserver).takeIf { it.isAlive }
                ?.removeOnWindowFocusChangeListener(focusListener)
            setTimerVisible(false)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Box(Modifier
            .fillMaxWidth()
            .height(48.dp), contentAlignment = Alignment.Center) {
            IconButton(onClick = { back("toolbar_back") }, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(
                    painterResource(R.drawable.ic_arrow_forward),
                    stringResource(R.string.cd_back),
                    tint = Color.White,
                    modifier = Modifier
                        .size(24.dp)
                        .scale(
                            scaleX = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -1f else 1f,
                            scaleY = 1f,
                        ),
                )
            }
            Text(
                text = stringResource(R.string.reward_okspin_title),
                modifier = Modifier.padding(horizontal = 48.dp),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    val view = createOkSpinWebView(context).apply {
                        webViewClient = object : WebViewClient() {
                            private val resourceDiagnostics = mutableSetOf<String>()

                            private fun logResourceDiagnostic(message: String) {
                                if (!BuildConfig.SHOW_LOG || resourceDiagnostics.size >= 16) return
                                if (resourceDiagnostics.add(message)) logNavigation(message)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                if (!isActiveWebView(view)) return true
                                val inLanding = listHistoryEntry != null
                                val rawUrl = request.url.toString()
                                logNavigation("rawUrl = $rawUrl")
                                if (request.isForMainFrame && handleWebAction(view, rawUrl)) return true
                                val target = rawUrl.toHttpUrlOrNull()
                                val allowed = if (inLanding) {
                                    target != null && target.username.isEmpty() && target.password.isEmpty()
                                } else {
                                    target?.isOkSpinListUrl() == true
                                }
                                if (request.isForMainFrame) {
                                    val targetOrigin = rawUrl.okSpinOriginForLog()
                                    val page = if (inLanding) "landing" else "list"
                                    val event = if (request.isRedirect) "redirect" else "navigation"
                                    logNavigation(
                                        "$event page=$page from=$lastRequestedOrigin to=$targetOrigin allowed=$allowed",
                                    )
                                    if (allowed) lastRequestedOrigin = targetOrigin
                                } else if (!allowed && BuildConfig.SHOW_LOG) {
                                    val scheme = when (request.url.scheme) {
                                        "http", "https", "about", "blob", "data", "native" -> request.url.scheme
                                        else -> "other"
                                    }
                                    logResourceDiagnostic(
                                        "subframe navigation blocked scheme=$scheme origin=${rawUrl.okSpinOriginForLog()}",
                                    )
                                }
                                return !allowed
                            }

                            override fun onPageStarted(
                                view: WebView,
                                url: String,
                                favicon: Bitmap?
                            ) {
                                if (!isActiveWebView(view)) return
                                resourceDiagnostics.clear()
                                if (listHistoryEntry == null) setLoaded(false)
                            }

                            override fun onPageCommitVisible(view: WebView, url: String) {
                                if (!isActiveWebView(view)) return
                                val page = if (listHistoryEntry != null) "landing" else "list"
                                lastRequestedOrigin = url.okSpinOriginForLog()
                                logNavigation(
                                    "page visible page=$page origin=$lastRequestedOrigin " +
                                        "width=${view.width} height=${view.height}",
                                )
                                if (listHistoryEntry == null && !failed && url.toHttpUrlOrNull()?.isOkSpinListUrl() == true) {
                                    restoringList = false
                                    setLoaded(true)
                                    syncTimerVisibility()
                                    listLoad.onListVisible()
                                }
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                if (!isActiveWebView(view) || failed || listHistoryEntry != null) return
                                listLoad.onPageFinished(url, view.url)
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                if (!isActiveWebView(view)) return
                                // 同一文档的历史跳转可能没有新的页面提交回调。
                                if (restoringList && loaded && url.toHttpUrlOrNull()?.isOkSpinListUrl() == true) {
                                    restoringList = false
                                    logNavigation("list history restored origin=${url.okSpinOriginForLog()}")
                                }
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: WebResourceError
                            ) {
                                onLoadError(view, request, error.errorCode, "web")
                            }

                            override fun onReceivedHttpError(
                                view: WebView,
                                request: WebResourceRequest,
                                response: WebResourceResponse
                            ) {
                                onLoadError(view, request, response.statusCode, "http")
                            }

                            private fun onLoadError(view: WebView, request: WebResourceRequest, code: Int, type: String) {
                                if (!isActiveWebView(view)) return
                                if (!request.isForMainFrame) {
                                    if (BuildConfig.SHOW_LOG) {
                                        logResourceDiagnostic(
                                            "subresource load failed type=$type code=$code " +
                                                "origin=${request.url.toString().okSpinOriginForLog()}",
                                        )
                                    }
                                    return
                                }
                                val entry = listHistoryEntry
                                val page = if (entry != null) "landing" else "list"
                                CoreLogger.w(
                                    "OkSpin: load failed adSessionId=${session.id} page=$page type=$type code=$code " +
                                        "origin=${request.url.toString().okSpinOriginForLog()}",
                                )
                                if (entry != null) {
                                    returnToList(view, entry, "landing_load_failed")
                                    showUnavailableLink()
                                    return
                                }
                                restoringList = false
                                listLoad.cancel()
                                failed = true
                                setLoaded(false)
                            }
                        }
                    }
                    // 由原生容器布局 WebView，避免部分版本将 CSS 视口高度算成 0。
                    FrameLayout(context).apply {
                        addView(
                            view,
                            FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT,
                            ),
                        )
                        webView = view
                        loadList(view, "initial")
                    }
                },
                onRelease = { container ->
                    val view = container.getChildAt(0) as? WebView ?: return@AndroidView
                    if (webView === view) webView = null
                    // 先解绑持有页面状态的回调，再停止加载并销毁实例。
                    view.webViewClient = WebViewClient()
                    view.stopLoading()
                    container.removeView(view)
                    view.destroy()
                },
            )
            if (listHistoryEntry == null && failed) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(onClick = { webView?.let { loadList(it, "retry") } }) { Text(stringResource(R.string.retry)) }
                }
            } else if (listHistoryEntry == null && !loaded) {
                CircularProgressIndicator(
                    Modifier.align(Alignment.Center),
                    color = Color(0xFF7850FD)
                )
            }
        }
    }
    exitReminderSeconds?.let { seconds ->
        // Resolve strings here so the dialog uses the screen's app locale.
        val reminderText = stringResource(
            R.string.reward_okspin_play_more,
            seconds,
            walletCoinNumber(session.rewardCoins),
        )
        val continueLabel = stringResource(R.string.reward_okspin_continue)
        val exitLabel = stringResource(R.string.exit_retention_exit)
        AlertDialog(
            onDismissRequest = ::continuePlaying,
            text = { Text(reminderText) },
            confirmButton = {
                TextButton(onClick = ::continuePlaying) { Text(continueLabel) }
            },
            dismissButton = {
                TextButton(onClick = ::returnToApp) { Text(exitLabel) }
            },
        )
    }
}

private fun createOkSpinWebView(context: Context) = WebView(context).apply {
    setBackgroundColor(android.graphics.Color.BLACK)
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    settings.javaScriptCanOpenWindowsAutomatically = false
}
