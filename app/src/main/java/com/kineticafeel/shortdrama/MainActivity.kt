package com.kineticafeel.shortdrama

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import com.kineticafeel.shortdrama.ui.components.OfflineNetworkDialog
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.ColdSplashConfig
import com.kineticafeel.shortdrama.config.FloatingRemindersConfig
import com.kineticafeel.shortdrama.config.MoneyConfigLoader
import com.kineticafeel.shortdrama.floating.FloatingPermissionController
import com.kineticafeel.shortdrama.floating.FloatingPermissionDialog
import com.kineticafeel.shortdrama.floating.LocalFloatingPermissionController
import com.kineticafeel.shortdrama.floating.rememberFloatingPermissionController
import com.kineticafeel.shortdrama.i18n.AppLocaleProvider
import com.kineticafeel.shortdrama.launcher.LauncherShortcuts
import com.kineticafeel.shortdrama.launcher.PlaybackLaunchRequest
import com.kineticafeel.shortdrama.pushintegration.PushTrackingController
import com.kineticafeel.shortdrama.ui.MainScreen
import com.kineticafeel.shortdrama.ui.network.NetworkDebugSwitches
import com.kineticafeel.shortdrama.ui.network.RewardTimeDebugSwitches
import com.kineticafeel.shortdrama.ui.network.hasAccurateRemoteTime
import com.kineticafeel.shortdrama.ui.network.hasRemoteInternetConnection
import com.kineticafeel.shortdrama.ui.navigation.DramaListKind
import com.kineticafeel.shortdrama.ui.screens.splash.SplashScreen
import com.kineticafeel.shortdrama.ui.theme.ShortDramaTheme
import com.kineticafeel.shortdrama.ui.uninstall.UninstallActivity
import com.kineticafeel.push.NotificationTracking
import com.kineticafeel.push.PushCenter
import com.kineticafeel.push.PushDestination
import com.kineticafeel.push.PushPermission
import com.kineticafeel.push.PushTypeIds
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.android.common.bill.ads.util.GoogleMobileAdsConsentManager
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.AppOpenHotStartSuppression
import com.kineticafeel.shortdrama.ad.hasCachedAppOpenAd
import com.kineticafeel.shortdrama.ad.showAppOpenAd
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import com.kineticafeel.shortdrama.pushintegration.ResidentNotificationRouting
import com.kineticafeel.shortdrama.pushintegration.ResidentProgressNotifications
import net.corekit.core.log.CoreLogger

private const val SplashAdLoadProgressMillis = 7000
private const val SplashAdStartDelayMillis = 100L
private val NavigationBarStyle = SystemBarStyle.dark(android.graphics.Color.rgb(0, 10, 24))

internal fun shouldSuppressHotStartAppOpenForPush(typeId: String): Boolean =
    typeId == PushTypeIds.CHECK_IN

internal fun shouldOpenPendingUninstall(
    showSplash: Boolean,
    pendingUninstallLaunch: Boolean,
    hotStartPending: Boolean,
    hotStartResolutionInFlight: Boolean,
): Boolean = pendingUninstallLaunch &&
    !showSplash &&
    !hotStartPending &&
    !hotStartResolutionInFlight

internal class HotStartAppOpenGate {
    var pending by mutableStateOf(false)
        private set

    fun onProcessStopped(eligible: Boolean) {
        pending = eligible
    }

    fun consumeOnProcessResumed(suppressed: Boolean = false): Boolean {
        if (!pending) return false
        pending = false
        return !suppressed
    }
}

class MainActivity : FragmentActivity() {
    private var pendingShortcutListKind by mutableStateOf<DramaListKind?>(null)
    private var pendingPlaybackLaunchRequest by mutableStateOf<PlaybackLaunchRequest?>(null)
    private var pendingPushDestination by mutableStateOf<PushDestination?>(null)
    private var pendingUninstallLaunch by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        ResidentNotificationRouting.consumeIntent(this, intent, suppressHotStart = false)
        pendingShortcutListKind = LauncherShortcuts.readDramaListKind(intent)
        pendingPlaybackLaunchRequest = LauncherShortcuts.readPlaybackLaunchRequest(intent)
        pendingUninstallLaunch = LauncherShortcuts.isUninstallLaunch(intent)
        if (savedInstanceState == null && pendingUninstallLaunch) {
            ReelPerksAnalytics.uninstallShortcutClick()
        }
        val pushOpen = PushCenter.consumeOpenIntent(intent)
        pendingPushDestination = pushOpen?.destination
        if (pushOpen != null || LauncherShortcuts.shouldReportAppLaunch(intent)) {
            ReelPerksAnalytics.appLaunch(
                context = this,
                launchSource = if (pushOpen != null) {
                    ReelPerksAnalytics.LaunchSource.PUSH
                } else {
                    LauncherShortcuts.launchSource(intent)
                },
            )
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = NavigationBarStyle,
        )
        super.onCreate(savedInstanceState)
        FloatingPermissionController.updatePip(this, isInPictureInPictureMode)
        addOnPictureInPictureModeChangedListener { info ->
            FloatingPermissionController.updatePip(this, info.isInPictureInPictureMode)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashView ->
                splashView.animate()
                    .alpha(0f)
                    .setDuration(150L)
                    .withEndAction { splashView.remove() }
                    .start()
            }
        }
        setContent {
            AppLocaleProvider {
                ShortDramaTheme {
                    Box(Modifier.fillMaxSize()) {
                        val context = LocalContext.current
                        val scope = rememberCoroutineScope()
                        val moneyEnabled = remember { MoneyConfigLoader.load(context) }
                        var initialNetworkCheckStarted by rememberSaveable { mutableStateOf(false) }
                        var showOfflineDialog by rememberSaveable { mutableStateOf(false) }
                        var offlineRetryFailed by rememberSaveable { mutableStateOf(false) }
                        var offlineChecking by remember { mutableStateOf(false) }
                        var networkCheckDeferred by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
                        var onlineConfirmed by rememberSaveable { mutableStateOf(false) }
                        var showTimeDialog by rememberSaveable { mutableStateOf(false) }
                        var timeRetryFailed by rememberSaveable { mutableStateOf(false) }
                        var timeChecking by remember { mutableStateOf(false) }
                        var timeConfirmed by rememberSaveable { mutableStateOf(false) }
                        var timeCheckDeferred by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
                        var homeRefreshTick by rememberSaveable { mutableIntStateOf(0) }
                        // Process-local launch gate: a restored Activity must not carry a previous process's
                        // permission attempt across a real cold start.
                        var umpConsentResolved by remember { mutableStateOf(false) }
                        var pushPermissionResolved by remember { mutableStateOf(false) }
                        var pushPermissionRequestInFlight by remember { mutableStateOf(false) }
                        val floatingPermission = rememberFloatingPermissionController()
                        val lifecycleOwner = LocalLifecycleOwner.current
                        val notificationPermissionLauncher = rememberLauncherForActivityResult(
                            ActivityResultContracts.RequestPermission()
                        ) { granted ->
                            PushTrackingController.permissionResult(
                                context = context,
                                source = PushTrackingController.PermissionSource.LAUNCH,
                                granted = granted,
                            )
                            PushTrackingController.permissionStatus(
                                context = context,
                                source = PushTrackingController.PermissionSource.LAUNCH,
                            )
                            // Granted, denied, a dismissed dialog, and an immediately ignored system request all
                            // settle the launch gate. A new process may attempt the Android prompt again.
                            ResidentProgressNotifications.refresh()
                            pushPermissionRequestInFlight = false
                            pushPermissionResolved = true
                        }

                        fun applyNetworkGateResult(
                            connected: Boolean,
                            markRetryFailed: Boolean,
                            refreshHomeOnConnected: Boolean,
                        ) {
                            if (connected) {
                                showOfflineDialog = false
                                offlineRetryFailed = false
                                onlineConfirmed = true
                                if (refreshHomeOnConnected) homeRefreshTick++
                            } else {
                                showOfflineDialog = true
                                if (markRetryFailed) offlineRetryFailed = true
                                onlineConfirmed = false
                                timeConfirmed = false
                            }
                        }

                        suspend fun checkNetworkGate(
                            markRetryFailed: Boolean,
                            refreshHomeOnConnected: Boolean,
                        ): Boolean {
                            if (!NetworkDebugSwitches.isRemoteNetworkCheckEnabled(context)) {
                                applyNetworkGateResult(
                                    connected = true,
                                    markRetryFailed = false,
                                    refreshHomeOnConnected = refreshHomeOnConnected,
                                )
                                return true
                            }
                            // Startup, resume and retry must await the same check, rather than
                            // reading the previous (possibly still false) online state.
                            networkCheckDeferred?.let { return it.await() }
                            val deferred = CompletableDeferred<Boolean>()
                            networkCheckDeferred = deferred
                            offlineChecking = true
                            return try {
                                val connected = context.applicationContext.hasRemoteInternetConnection()
                                applyNetworkGateResult(
                                    connected = connected,
                                    markRetryFailed = markRetryFailed,
                                    refreshHomeOnConnected = refreshHomeOnConnected,
                                )
                                deferred.complete(connected)
                                connected
                            } finally {
                                offlineChecking = false
                                networkCheckDeferred = null
                                if (!deferred.isCompleted) deferred.cancel()
                            }
                        }

                        fun applyTimeGateResult(accurate: Boolean, markRetryFailed: Boolean) {
                            if (accurate) {
                                showTimeDialog = false
                                timeRetryFailed = false
                                timeConfirmed = true
                            } else {
                                showTimeDialog = true
                                if (markRetryFailed) timeRetryFailed = true
                                timeConfirmed = false
                            }
                        }

                        suspend fun checkTimeGate(markRetryFailed: Boolean): Boolean {
                            if (!RewardTimeDebugSwitches.isRemoteTimeCheckEnabled(context)) {
                                applyTimeGateResult(accurate = true, markRetryFailed = false)
                                return true
                            }
                            timeCheckDeferred?.let { return it.await() }
                            val deferred = CompletableDeferred<Boolean>()
                            timeCheckDeferred = deferred
                            timeChecking = true
                            timeConfirmed = false
                            return try {
                                val accurate = runCatching {
                                    context.applicationContext.hasAccurateRemoteTime()
                                }.getOrDefault(false)
                                applyTimeGateResult(accurate, markRetryFailed)
                                deferred.complete(accurate)
                                accurate
                            } finally {
                                timeChecking = false
                                timeCheckDeferred = null
                                if (!deferred.isCompleted) deferred.cancel()
                            }
                        }

                        suspend fun checkAppGates(
                            markNetworkRetryFailed: Boolean,
                            markTimeRetryFailed: Boolean,
                            refreshHomeOnConnected: Boolean,
                        ): Boolean {
                            val connected = checkNetworkGate(
                                markRetryFailed = markNetworkRetryFailed,
                                refreshHomeOnConnected = refreshHomeOnConnected,
                            )
                            if (!connected) return false
                            return checkTimeGate(markRetryFailed = markTimeRetryFailed)
                        }

                        fun launchAppGateCheck(
                            markNetworkRetryFailed: Boolean = false,
                            markTimeRetryFailed: Boolean = false,
                            refreshHomeOnConnected: Boolean = true,
                        ) {
                            scope.launch {
                                checkAppGates(
                                    markNetworkRetryFailed = markNetworkRetryFailed,
                                    markTimeRetryFailed = markTimeRetryFailed,
                                    refreshHomeOnConnected = refreshHomeOnConnected,
                                )
                            }
                        }

                        LaunchedEffect(Unit) {
                            if (!initialNetworkCheckStarted) {
                                initialNetworkCheckStarted = true
                                checkAppGates(
                                    markNetworkRetryFailed = false,
                                    markTimeRetryFailed = false,
                                    refreshHomeOnConnected = false,
                                )
                                offlineRetryFailed = false
                                timeRetryFailed = false
                            }
                        }

                        DisposableEffect(lifecycleOwner) {
                            val observer = LifecycleEventObserver { _, event ->
                                if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_RESUME) {
                                    launchAppGateCheck()
                                }
                            }
                            lifecycleOwner.lifecycle.addObserver(observer)
                            onDispose {
                                lifecycleOwner.lifecycle.removeObserver(observer)
                            }
                        }

                        // 开屏覆盖层：冷启动开屏广告无缓存时 SDK 竞价最多等待 7s；进度同步跑满，
                        // SDK 回调 loaded=true 时直接补满，广告失败/跳过时也随 7s 窗口自然结束。
                        var showSplash by remember { mutableStateOf(true) }
                        var foregroundAppOpenShowing by remember { mutableStateOf(false) }
                        var hotStartResolutionInFlight by remember { mutableStateOf(false) }
                        val hotStartAppOpenGate = remember { HotStartAppOpenGate() }
                        val processLifecycleOwner = remember { ProcessLifecycleOwner.get() }
                        val progress = remember { Animatable(0f) }

                        LaunchedEffect(
                            showSplash,
                            onlineConfirmed,
                            timeConfirmed,
                            umpConsentResolved,
                            pushPermissionResolved,
                            pushPermissionRequestInFlight,
                        ) {
                            if (
                                showSplash ||
                                !onlineConfirmed ||
                                !timeConfirmed ||
                                !umpConsentResolved ||
                                pushPermissionResolved ||
                                pushPermissionRequestInFlight
                            ) {
                                return@LaunchedEffect
                            }
                            if (PushPermission.shouldRequestOnLaunch(context)) {
                                pushPermissionRequestInFlight = true
                                PushTrackingController.permissionDialogShown(
                                    context = context,
                                    source = PushTrackingController.PermissionSource.LAUNCH,
                                )
                                notificationPermissionLauncher.launch(PushPermission.runtimePermission)
                            } else {
                                PushTrackingController.permissionDefaultAllowed(context, PushTrackingController.PermissionSource.LAUNCH)
                                PushTrackingController.permissionStatus(
                                    context = context,
                                    source = PushTrackingController.PermissionSource.LAUNCH,
                                )
                                pushPermissionResolved = true
                            }
                        }

                        LaunchedEffect(
                            showSplash, onlineConfirmed, timeConfirmed, umpConsentResolved, pushPermissionResolved,
                            pushPermissionRequestInFlight, floatingPermission.awaitingSettingsReturn,
                        ) {
                            floatingPermission.onLaunchGatesChanged(
                                ready = !showSplash && onlineConfirmed && timeConfirmed &&
                                    umpConsentResolved && pushPermissionResolved && !pushPermissionRequestInFlight,
                            )
                        }

                        // 首页挂载后的首个弹框流程：bill SDK 内部先查询并缓存国家码，只有
                        // GDPR 地区才会真正展示 UMP；完成（或失败兜底）后才放行通知权限及业务弹框。
                        LaunchedEffect(showSplash, onlineConfirmed, timeConfirmed) {
                            if (
                                showSplash ||
                                !onlineConfirmed ||
                                !timeConfirmed ||
                                umpConsentResolved
                            ) {
                                return@LaunchedEffect
                            }
                            try {
                                GoogleMobileAdsConsentManager
                                    .getInstance(context.applicationContext)
                                    .gatherConsent(this@MainActivity)
                            } finally {
                                umpConsentResolved = true
                            }
                        }

                        LaunchedEffect(Unit) {
                            if (!showSplash) {
                                floatingPermission.applyFeatureEnabled(FloatingRemindersConfig.resolveForStartup())
                                return@LaunchedEffect
                            }
                            val coldStartAt = SystemClock.elapsedRealtime()
                            fun logColdStart(stage: String) {
                                CoreLogger.d("ColdSplash: $stage, elapsedMs=${SystemClock.elapsedRealtime() - coldStartAt}")
                            }
                            coroutineScope {
                                val floatingEnabled = async { FloatingRemindersConfig.resolveForStartup() }
                                val coldSplashEnabled = async { ColdSplashConfig.resolveForStartup() }
                                val adLoaded = CompletableDeferred<Unit>()
                                val appOpenAd = async {
                                    delay(SplashAdStartDelayMillis)
                                    val enabled = coldSplashEnabled.await()
                                    logColdStart("ad decision enabled=$enabled")
                                    if (!enabled) return@async
                                    val app = context.applicationContext as? ShortDramaApp
                                    val adsInitialized = withContext(Dispatchers.IO) {
                                        app?.awaitAdsInitialized() == true
                                    }
                                    logColdStart("ad SDK ready=$adsInitialized")
                                    if (adsInitialized) {
                                        logColdStart("ad show requested")
                                        showAppOpenAd(
                                            activity = this@MainActivity,
                                            position = AdPositions.APP_OPEN,
                                            competeWithInterstitial = true,
                                            onLoaded = { isLoaded ->
                                                logColdStart("ad loaded=$isLoaded")
                                                if (isLoaded) {
                                                    adLoaded.complete(Unit)
                                                }
                                            },
                                        )
                                    }
                                }
                                val progressDriver = launch {
                                    logColdStart("progress started")
                                    progress.animateTo(
                                        targetValue = 1f,
                                        animationSpec = tween(
                                            SplashAdLoadProgressMillis,
                                            easing = LinearEasing,
                                        ),
                                    )
                                }
                                val progressCompleter = launch {
                                    adLoaded.await()
                                    progressDriver.cancelAndJoin()
                                    progress.snapTo(1f)
                                }
                                appOpenAd.await()
                                logColdStart("ad flow completed")
                                adLoaded.complete(Unit)
                                progressCompleter.join()
                                floatingPermission.applyFeatureEnabled(floatingEnabled.await())
                            }
                            logColdStart("enter main")
                            showSplash = false
                            (context.applicationContext as? ShortDramaApp)?.preloadAllAds()
                        }

                        // 热启动完全跟随进程生命周期：只有整个 App 进后台才标记候选，并且只在
                        // 进程回前台的 ON_RESUME 消费。ProcessLifecycleOwner 会合并 Activity 切换，
                        // 因此 MainActivity -> UninstallActivity -> MainActivity 不会触发开屏广告。
                        DisposableEffect(processLifecycleOwner, showSplash) {
                            if (showSplash) {
                                onDispose {}
                            } else {
                                val observer = LifecycleEventObserver { _, event ->
                                    when (event) {
                                        Lifecycle.Event.ON_STOP -> {
                                            ResidentNotificationRouting.onProcessStopped()
                                            hotStartAppOpenGate.onProcessStopped(
                                                eligible = !foregroundAppOpenShowing &&
                                                    !floatingPermission.awaitingSettingsReturn &&
                                                    !AppOpenHotStartSuppression.shouldSuppressHotStart(),
                                            )
                                        }

                                        Lifecycle.Event.ON_RESUME -> {
                                            val residentReturn = ResidentNotificationRouting.consumeReturnSuppression()
                                            if (!hotStartAppOpenGate.consumeOnProcessResumed(suppressed = residentReturn)) {
                                                return@LifecycleEventObserver
                                            }
                                            hotStartResolutionInFlight = true
                                            // ProcessLifecycleOwner 可能先于 Activity LifecycleRegistry
                                            // 分发 ON_RESUME；让出一次主线程后再确认 MainActivity 是宿主。
                                            scope.launch {
                                                try {
                                                    yield()
                                                    if (!lifecycleOwner.lifecycle.currentState.isAtLeast(
                                                            Lifecycle.State.RESUMED
                                                        ) || foregroundAppOpenShowing
                                                    ) {
                                                        return@launch
                                                    }
                                                    val suppressForPush =
                                                        AppOpenHotStartSuppression.consumeNextHotStartSuppression()
                                                    if (suppressForPush || !hasCachedAppOpenAd()) {
                                                        return@launch
                                                    }
                                                    foregroundAppOpenShowing = true
                                                    try {
                                                        showAppOpenAd(
                                                            activity = this@MainActivity,
                                                            position = AdPositions.APP_OPEN,
                                                            competeWithInterstitial = false,
                                                        )
                                                    } finally {
                                                        foregroundAppOpenShowing = false
                                                    }
                                                } finally {
                                                    hotStartResolutionInFlight = false
                                                }
                                            }
                                        }

                                        else -> Unit
                                    }
                                }
                                processLifecycleOwner.lifecycle.addObserver(observer)
                                onDispose {
                                    processLifecycleOwner.lifecycle.removeObserver(observer)
                                }
                            }
                        }

                        // 桌面卸载入口与历史/收藏一致：先完成 MainActivity 的冷/热启动开屏流程，
                        // 再进入卸载页。消费 action 可避免 Activity 重建后重复打开。
                        LaunchedEffect(
                            showSplash,
                            pendingUninstallLaunch,
                            hotStartAppOpenGate.pending,
                            hotStartResolutionInFlight,
                        ) {
                            if (!shouldOpenPendingUninstall(
                                    showSplash = showSplash,
                                    pendingUninstallLaunch = pendingUninstallLaunch,
                                    hotStartPending = hotStartAppOpenGate.pending,
                                    hotStartResolutionInFlight = hotStartResolutionInFlight,
                                )
                            ) {
                                return@LaunchedEffect
                            }
                            pendingUninstallLaunch = false
                            LauncherShortcuts.clearUninstallLaunch(intent)
                            startActivity(Intent(this@MainActivity, UninstallActivity::class.java))
                        }

                        // 开屏动画期间不挂载主界面：首页的同步资源解码（painterResource）与
                        // 配置读取会占用主线程，若与开屏动画同帧执行会丢帧卡顿。等开屏结束再挂载，
                        // 让冷启动开销落在淡出之后，开屏动画独占主线程保持顺滑。
                        if (!showSplash) {
                            CompositionLocalProvider(LocalFloatingPermissionController provides floatingPermission) {
                                MainScreen(
                                    networkReadyForRewards = onlineConfirmed && timeConfirmed,
                                    ensureRewardTimeReady = {
                                        checkAppGates(
                                            markNetworkRetryFailed = false,
                                            markTimeRetryFailed = false,
                                            refreshHomeOnConnected = true,
                                        )
                                    },
                                    homeRefreshTick = homeRefreshTick,
                                    fullscreenAdShowing = foregroundAppOpenShowing,
                                    launchRewardsAllowed =
                                        umpConsentResolved &&
                                            pushPermissionResolved &&
                                            !pushPermissionRequestInFlight && floatingPermission.launchResolved,
                                    shortcutListKind = pendingShortcutListKind,
                                    onShortcutListConsumed = {
                                        pendingShortcutListKind = null
                                        LauncherShortcuts.clearDramaListKind(intent)
                                    },
                                    playbackLaunchRequest = pendingPlaybackLaunchRequest,
                                    onPlaybackLaunchConsumed = {
                                        pendingPlaybackLaunchRequest = null
                                        LauncherShortcuts.clearPlaybackLaunchRequest(intent)
                                    },
                                    pushDestination = pendingPushDestination,
                                    onPushDestinationConsumed = { pendingPushDestination = null },
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = showSplash,
                            enter = EnterTransition.None,
                            exit = fadeOut(tween(400)),
                        ) {
                            SplashScreen(progress = progress.value, moneyEnabled = moneyEnabled)
                        }

                        if (floatingPermission.promptVisible) {
                            FloatingPermissionDialog(
                                onNotNow = floatingPermission::dismissPrompt,
                                onSettings = { floatingPermission.openSettings() },
                                onShown = floatingPermission::onPromptShown,
                            )
                        }

                        // 离线阻塞弹框：放在 Activity 根层，确保开屏 / 首页 / 奖励弹框之前先拦住用户。
                        if (showOfflineDialog) {
                            OfflineNetworkDialog(
                                title = stringResource(R.string.offline_dialog_title),
                                message = stringResource(R.string.offline_dialog_message),
                                confirmText = stringResource(R.string.offline_dialog_confirm),
                                checking = offlineChecking,
                                retryMessage = if (offlineRetryFailed) {
                                    stringResource(R.string.offline_dialog_retry)
                                } else {
                                    null
                                },
                                onConfirm = {
                                    if (offlineChecking) return@OfflineNetworkDialog
                                    launchAppGateCheck(
                                        markNetworkRetryFailed = true,
                                        markTimeRetryFailed = false,
                                    )
                                },
                            )
                        } else if (showTimeDialog) {
                            OfflineNetworkDialog(
                                title = stringResource(R.string.time_dialog_title),
                                message = stringResource(R.string.time_dialog_message),
                                confirmText = stringResource(R.string.time_dialog_confirm),
                                checking = timeChecking,
                                retryMessage = if (timeRetryFailed) {
                                    stringResource(R.string.time_dialog_retry)
                                } else {
                                    null
                                },
                                onConfirm = {
                                    if (timeChecking) return@OfflineNetworkDialog
                                    launchAppGateCheck(
                                        markNetworkRetryFailed = false,
                                        markTimeRetryFailed = true,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        NotificationTracking.appEntered()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ResidentNotificationRouting.consumeIntent(this, intent)
        pendingShortcutListKind = LauncherShortcuts.readDramaListKind(intent)
        pendingPlaybackLaunchRequest = LauncherShortcuts.readPlaybackLaunchRequest(intent)
        pendingUninstallLaunch = LauncherShortcuts.isUninstallLaunch(intent)
        if (pendingUninstallLaunch) {
            ReelPerksAnalytics.uninstallShortcutClick()
        }
        val pushOpen = PushCenter.consumeOpenIntent(intent)
        pushOpen?.let {
            if (shouldSuppressHotStartAppOpenForPush(pushOpen.typeId)) {
                AppOpenHotStartSuppression.suppressNextHotStart()
            }
            pendingPushDestination = pushOpen.destination
        }
        if (pushOpen != null || LauncherShortcuts.shouldReportAppLaunch(intent)) {
            ReelPerksAnalytics.appLaunch(
                context = this,
                launchSource = if (pushOpen != null) {
                    ReelPerksAnalytics.LaunchSource.PUSH
                } else {
                    LauncherShortcuts.launchSource(intent)
                },
            )
        }
    }
}
