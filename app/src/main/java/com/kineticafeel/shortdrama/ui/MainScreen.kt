package com.kineticafeel.shortdrama.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.fragment.app.FragmentActivity
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.showInterstitial
import com.kineticafeel.shortdrama.ad.showEpisodeAd
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.LocalMoneyEnabled
import com.kineticafeel.shortdrama.config.MoneyConfigLoader
import com.kineticafeel.shortdrama.config.PlaybackBackHomeInterstitialConfig
import com.kineticafeel.shortdrama.config.TabConfigLoader
import com.kineticafeel.shortdrama.config.specialWithdrawEnabled
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.data.ContinueWatchingTarget
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.data.db.AppDatabase
import com.kineticafeel.shortdrama.data.economy.CashPoolRepository
import com.kineticafeel.shortdrama.data.economy.OkSpinRepository
import com.kineticafeel.shortdrama.data.economy.OkSpinSession
import com.kineticafeel.shortdrama.data.economy.OkSpinOutcome
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.i18n.dramaLocale
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.components.LocalWalletActions
import com.kineticafeel.shortdrama.ui.components.WalletSpinHost
import com.kineticafeel.shortdrama.ui.components.canDouble
import com.kineticafeel.shortdrama.ui.components.claimChest
import com.kineticafeel.shortdrama.ui.components.coinCount
import com.kineticafeel.shortdrama.ui.components.rememberWalletActions
import com.kineticafeel.shortdrama.ui.screens.tasks.CashPoolScreen
import com.kineticafeel.shortdrama.ui.screens.tasks.OkSpinWebScreen
import com.kineticafeel.shortdrama.R
import android.widget.Toast
import com.kineticafeel.shortdrama.data.economy.RewardCenter
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.BalanceBadgeAnchor
import com.kineticafeel.shortdrama.ui.components.BottomBar
import com.kineticafeel.shortdrama.ui.components.LocalBalanceBadgeAnchor
import com.kineticafeel.shortdrama.ui.components.LocalHomeTreasureChestController
import com.kineticafeel.shortdrama.ui.components.LocalRewardClaimFlow
import com.kineticafeel.shortdrama.ui.components.NewUserRewardDialog
import com.kineticafeel.shortdrama.ui.components.NewUserRewardFlightOverlay
import com.kineticafeel.shortdrama.ui.components.RewardClaimFlowHost
import com.kineticafeel.shortdrama.ui.components.rememberHomeTreasureChestController
import com.kineticafeel.shortdrama.ui.components.rememberNewUserRewardTexts
import com.kineticafeel.shortdrama.ui.components.rememberRewardClaimFlowController
import com.kineticafeel.shortdrama.ui.exit.ExitRetentionDialog
import com.kineticafeel.shortdrama.ui.exit.ExitRetentionPrimaryAction
import com.kineticafeel.shortdrama.ui.exit.ExitRetentionPrompt
import com.kineticafeel.shortdrama.ui.exit.rememberExitRetentionController
import com.kineticafeel.shortdrama.ui.guide.GuideStore
import com.kineticafeel.shortdrama.ui.guide.HomeFirstGuideOverlay
import com.kineticafeel.shortdrama.ui.guide.HomeGuideController
import com.kineticafeel.shortdrama.ui.guide.LocalHomeGuideController
import com.kineticafeel.shortdrama.ui.navigation.AppNavigator
import com.kineticafeel.shortdrama.ui.navigation.AppRoute
import com.kineticafeel.shortdrama.ui.navigation.DramaListKind
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.launcher.PlaybackLaunchRequest
import com.kineticafeel.shortdrama.ui.navigation.LocalFullscreenAdShowing
import com.kineticafeel.shortdrama.ui.navigation.LocalHomeRefreshTick
import com.kineticafeel.shortdrama.ui.navigation.LocalOverlayVisible
import com.kineticafeel.shortdrama.ui.navigation.LocalSelectTab
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.navigation.TAB_KEY_DISCOVER
import com.kineticafeel.shortdrama.ui.navigation.TAB_KEY_FOR_YOU
import com.kineticafeel.shortdrama.ui.navigation.TAB_KEY_TASKS
import com.kineticafeel.shortdrama.ui.navigation.TabRegistry
import com.kineticafeel.shortdrama.ui.network.LocalRewardTimeGate
import com.kineticafeel.shortdrama.ui.network.RewardTimeGate
import com.kineticafeel.shortdrama.ui.pip.LocalPipEnabledState
import com.kineticafeel.shortdrama.ui.pip.findActivity
import com.kineticafeel.shortdrama.ui.pip.rememberIsInPipMode
import com.kineticafeel.shortdrama.ui.screens.detail.DramaDetailScreen
import com.kineticafeel.shortdrama.ui.screens.list.DramaListScreen
import com.kineticafeel.shortdrama.ui.screens.player.DefaultQualityOption
import com.kineticafeel.shortdrama.ui.screens.player.DefaultSubtitleEnabled
import com.kineticafeel.shortdrama.ui.screens.player.LocalQualityState
import com.kineticafeel.shortdrama.ui.screens.player.LocalSubtitleEnabledState
import com.kineticafeel.shortdrama.ui.screens.player.PlayerScreen
import com.kineticafeel.shortdrama.ui.screens.search.SearchScreen
import com.kineticafeel.shortdrama.ui.screens.withdraw.WithdrawScreen
import com.kineticafeel.shortdrama.ui.screens.withdraw.WithdrawPayoutController
import com.kineticafeel.shortdrama.ui.screens.withdraw.WithdrawRecordsScreen
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.push.PushDestination
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import net.corekit.core.log.CoreLogger
import java.util.UUID
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.kineticafeel.shortdrama.pushintegration.ResidentNotificationRouting

/** 把一条 [AppRoute] 编码为 token 列表（用于返回栈的持久化）。 */
private fun AppRoute.encode(): List<String> = when (this) {
    is AppRoute.DramaList -> listOf("list", kind.name)
    is AppRoute.Player -> listOf("player", dramaId, startEpisode?.toString() ?: "", source)
    is AppRoute.DramaDetail -> listOf("detail", dramaId)
    is AppRoute.Search -> listOf(
        "search",
        revealOriginX?.toString().orEmpty(),
        revealOriginY?.toString().orEmpty(),
        source,
    )
    is AppRoute.Withdraw -> listOf("withdraw")
    is AppRoute.WithdrawRecords -> listOf("withdraw_records", rewardsFirst.toString())
    AppRoute.CashPool -> listOf("cash_pool")
}

/** 从 token 列表还原一条 [AppRoute]。 */
private fun decodeRoute(tokens: List<String>): AppRoute? = when (tokens.getOrNull(0)) {
    "list" -> AppRoute.DramaList(DramaListKind.valueOf(tokens[1]))
    "player" -> AppRoute.Player(
        dramaId = tokens[1],
        startEpisode = tokens.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toIntOrNull(),
        source = tokens.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: ReelPerksAnalytics.PlaySource.CARD,
    )
    "detail" -> AppRoute.DramaDetail(tokens[1])
    "search" -> AppRoute.Search(
        revealOriginX = tokens.getOrNull(1)?.toFloatOrNull(),
        revealOriginY = tokens.getOrNull(2)?.toFloatOrNull(),
        source = tokens.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: ReelPerksAnalytics.Page.DISCOVER,
    )
    "withdraw" -> AppRoute.Withdraw
    "withdraw_records" -> AppRoute.WithdrawRecords(tokens.getOrNull(1) == "true")
    "cash_pool" -> AppRoute.CashPool
    else -> null
}

/**
 * 让整条返回栈能在进程被回收后随 rememberSaveable 恢复。
 * 每条 route 编码为「长度 + tokens」，平铺进一个字符串列表。
 */
private val BackStackSaver = listSaver<List<AppRoute>, String>(
    save = { stack ->
        buildList {
            stack.forEach { route ->
                val tokens = route.encode()
                add(tokens.size.toString())
                addAll(tokens)
            }
        }
    },
    restore = { flat ->
        buildList {
            var i = 0
            while (i < flat.size) {
                val len = flat[i].toIntOrNull() ?: break
                val tokens = flat.subList(i + 1, i + 1 + len)
                decodeRoute(tokens)?.let { add(it) }
                i += 1 + len
            }
        }
    },
)

/**
 * App 主框架：底部 Tab + 内容区，外加一层全屏详情页 overlay。
 *
 * - 底部 Tab 列表完全由 assets/app/tab_config.json 驱动（开关 / 排序 / 文案）。
 * - 每个 Tab 的页面是独立 Composable；用 [rememberSaveableStateHolder] 让各 Tab
 *   各自保存自己的状态（滚动位置等），切换时互不影响。
 * - 通过 [LocalAppNavigator] 打开的详情页全屏盖在 Scaffold 之上（盖住底部 Tab 栏），
 *   支持系统返回键关闭。
 */
@Composable
fun MainScreen(
    networkReadyForRewards: Boolean = true,
    ensureRewardTimeReady: suspend () -> Boolean = { true },
    homeRefreshTick: Int = 0,
    fullscreenAdShowing: Boolean = false,
    launchRewardsAllowed: Boolean = true,
    shortcutListKind: DramaListKind? = null,
    onShortcutListConsumed: () -> Unit = {},
    playbackLaunchRequest: PlaybackLaunchRequest? = null,
    onPlaybackLaunchConsumed: () -> Unit = {},
    pushDestination: PushDestination? = null,
    onPushDestinationConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 开播放器广告（INT_EPISODE）需要 FragmentActivity；解析不到则跳过广告、仍正常打开。
    val episodeAdActivity = remember(context) { context.findActivity() as? FragmentActivity }
    val currency = LocalCurrencyController.current
    fun toast(message: Int) = Toast.makeText(context, context.appLocalizedContext().getString(message), Toast.LENGTH_SHORT).show()
    val tabs = remember { TabRegistry.resolve(TabConfigLoader.load(context)) }
    val moneyEnabled = remember { MoneyConfigLoader.load(context) }
    val pipEnabledState = rememberSaveable { mutableStateOf(false) }
    val qualityState = rememberSaveable { mutableStateOf(DefaultQualityOption) }
    val subtitleEnabledState = rememberSaveable { mutableStateOf(DefaultSubtitleEnabled) }
    val inPip = rememberIsInPipMode()

    if (tabs.isEmpty()) return // 配置把所有 tab 都关掉时，不渲染导航

    LaunchedEffect(Unit) {
        // 帧回调发生在绘制前，等到下一帧，确保首页已完成至少一帧绘制。
        withFrameNanos { }
        withFrameNanos { }
        try {
            WithdrawPayoutController.get(context).ensureLoggedIn()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // 预登录失败不阻塞首页，后续上报或提现仍会按原流程重新登录。
            CoreLogger.w("WithdrawPayoutController: home startup login failed", error)
        }
    }

    var selectedKey by rememberSaveable { mutableStateOf(tabs.first().key) }
    val current = tabs.firstOrNull { it.key == selectedKey } ?: tabs.first()
    var visitedKeys by rememberSaveable { mutableStateOf(listOf(current.key)) }
    val renderedKeys = if (current.key in visitedKeys) visitedKeys else visitedKeys + current.key
    fun selectTab(key: String) {
        if (tabs.any { it.key == key } && key != selectedKey) {
            ReelPerksAnalytics.tabSwitch(tabName = key, fromTab = selectedKey)
            selectedKey = key
        }
    }
    LaunchedEffect(current.key) {
        if (current.key !in visitedKeys) {
            visitedKeys = visitedKeys + current.key
        }
    }
    val stateHolder = rememberSaveableStateHolder()
    // overlay 各栈层各自保存状态（如搜索页关键词），被上层盖住再返回时不丢失。
    val overlayStateHolder = rememberSaveableStateHolder()

    // 全屏 overlay 返回栈：空 = 无；只渲染栈顶。入栈=push，back=pop。
    var backStack by rememberSaveable(stateSaver = BackStackSaver) { mutableStateOf<List<AppRoute>>(emptyList()) }
    var playerOpeningAdShowing by remember { mutableStateOf(false) }
    var playbackBackHomeReturnCount by rememberSaveable { mutableLongStateOf(0L) }
    val playbackBackHomeSessionId by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var playbackBackHomeInFlight by remember { mutableStateOf(false) }
    var playbackBackHomeInterstitialShowing by remember { mutableStateOf(false) }
    var okSpinSession by remember { mutableStateOf<OkSpinSession?>(null) }
    var okSpinOpening by remember { mutableStateOf(false) }
    var cashPoolOpening by remember { mutableStateOf(false) }
    val navigator = remember {
        object : AppNavigator {
            override fun openDramaList(kind: DramaListKind) { backStack = backStack + AppRoute.DramaList(kind) }
            override fun openPlayer(dramaId: String, startEpisode: Int?, source: String) {
                // 首页开播 / 观看完整版 / 详情点集都汇聚到此：先放 INT_EPISODE，关闭后再入栈。
                // 广告尽力展示且不抛出（无填充/失败即立即返回），不会阻断打开。
                scope.launch {
                    playerOpeningAdShowing = true
                    try {
                        showEpisodeAd(episodeAdActivity)
                    } finally {
                        playerOpeningAdShowing = false
                    }
                    backStack = backStack + AppRoute.Player(dramaId, startEpisode, source)
                }
            }
            override fun openDramaDetail(dramaId: String) { backStack = backStack + AppRoute.DramaDetail(dramaId) }
            override fun openSearch(revealOrigin: Offset?, source: String) {
                if (backStack.isEmpty()) {
                    ReelPerksAnalytics.searchStart(source)
                    backStack = backStack + AppRoute.Search(
                        revealOriginX = revealOrigin?.x,
                        revealOriginY = revealOrigin?.y,
                        source = source,
                    )
                }
            }
            override fun openWithdraw() {
                if (backStack.lastOrNull() != AppRoute.Withdraw) {
                    backStack = backStack + AppRoute.Withdraw
                }
            }
            override fun openWithdrawRecords() = openRecords(false)
            override fun openRewardHistory() = openRecords(true)
            private fun openRecords(rewardsFirst: Boolean) {
                val route = AppRoute.WithdrawRecords(rewardsFirst)
                if (backStack.lastOrNull() != route) backStack = backStack + route
            }
            override fun openCashPool() {
                if (!moneyEnabled || cashPoolOpening || backStack.lastOrNull() == AppRoute.CashPool) return
                cashPoolOpening = true
                val market = AppMarket.current()
                val previousRoute = backStack
                scope.launch {
                    try {
                        val period = CashPoolRepository.get(context).status(market)
                        if (period != null && backStack == previousRoute && AppMarket.current().key == market.key &&
                            CoinEconomyConfigManager.current()?.cashPool?.poolAmount(market.key) != null) {
                            backStack = backStack + AppRoute.CashPool
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        CoreLogger.w("CashPool: failed to open market=${market.key}", error)
                        toast(R.string.reward_activity_unavailable)
                    } finally {
                        cashPoolOpening = false
                    }
                }
            }
            override fun openInteractiveAd() {
                if (!moneyEnabled || okSpinOpening || okSpinSession != null) return
                val market = AppMarket.current()
                okSpinOpening = true
                scope.launch {
                    try {
                        okSpinSession = OkSpinRepository.get(context).start(market)
                        if (okSpinSession == null) {
                            toast(R.string.reward_activity_unavailable)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        CoreLogger.w("OkSpin: failed to start market=${market.key}", error)
                        toast(R.string.reward_activity_unavailable)
                    } finally { okSpinOpening = false }
                }
            }
            override fun back() { backStack = backStack.dropLast(1) }
        }
    }
    val top = backStack.lastOrNull()
    val residentRequest by ResidentNotificationRouting.request.collectAsState()
    val residentLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(residentRequest) {
        val request = residentRequest ?: return@LaunchedEffect
        residentLifecycle.withResumed { }
        if ((backStack.lastOrNull() as? AppRoute.Player)?.dramaId != request.dramaId) {
            backStack = backStack + AppRoute.Player(request.dramaId, request.episode, ReelPerksAnalytics.PlaySource.CARD)
        }
    }

    LaunchedEffect(playbackLaunchRequest) {
        playbackLaunchRequest?.let { request ->
            backStack = listOf(
                AppRoute.Player(
                    dramaId = request.dramaId,
                    startEpisode = request.episode,
                    source = request.source,
                )
            )
            onPlaybackLaunchConsumed()
        }
    }

    fun backFromPlayerToHome() {
        if (playbackBackHomeInFlight) return
        playbackBackHomeInFlight = true
        val returnCount = if (playbackBackHomeReturnCount == Long.MAX_VALUE) {
            1L
        } else {
            playbackBackHomeReturnCount + 1L
        }
        playbackBackHomeReturnCount = returnCount
        ReelPerksAnalytics.playbackBackHome(
            returnCount = returnCount,
            sessionId = playbackBackHomeSessionId,
        )

        scope.launch {
            try {
                val interval = PlaybackBackHomeInterstitialConfig.currentInterval()
                if (PlaybackBackHomeInterstitialConfig.shouldTrigger(returnCount, interval)) {
                    ReelPerksAnalytics.interstitialTrigger(
                        returnCount = returnCount,
                        interval = interval,
                        sessionId = playbackBackHomeSessionId,
                    )
                    playbackBackHomeInterstitialShowing = true
                    try {
                        showInterstitial(episodeAdActivity, AdPositions.PLAYBACK_BACK_HOME)
                    } finally {
                        playbackBackHomeInterstitialShowing = false
                    }
                }
                backStack = emptyList()
            } finally {
                playbackBackHomeInFlight = false
            }
        }
    }

    fun backFromOverlay() {
        if (top is AppRoute.Player && backStack.size == 1) {
            backFromPlayerToHome()
        } else {
            navigator.back()
        }
    }

    suspend fun resolveContinueWatchingTarget(locale: String): ContinueWatchingTarget? {
        val latest = AppDatabase.get(context).playbackDao().latestWatchedForReminder()
        return DramaRepository.get(context).resolveContinueWatchingTarget(locale, latest)
    }

    // 宝箱控制器：金钱开关开启时创建一个共享实例，Discover / Tasks 两 Tab 共用。
    // moneyEnabled 在本组合期内恒定，条件调用安全。
    val treasureChestController =
        if (moneyEnabled) rememberHomeTreasureChestController() else null
    val exitRetentionController =
        if (moneyEnabled) rememberExitRetentionController() else null

    // 统一领取流程（任务、圆环、宝箱）：广告返回后提交状态与余额，再展示到账弹框。
    val rewardClaimFlow = rememberRewardClaimFlowController()
    val rewardTimeGate = remember(ensureRewardTimeReady) { RewardTimeGate(ensureRewardTimeReady) }
    var exitRetentionPrompt by remember { mutableStateOf<ExitRetentionPrompt?>(null) }

    val walletConfig by CoinEconomyConfigManager.config.collectAsState()
    val walletActions = rememberWalletActions(rewardClaimFlow, rewardTimeGate)
    val wallet = remember(context) { RewardWallet.get(context) }
    val rewardCenter = remember(context, moneyEnabled) { if (moneyEnabled) RewardCenter.get(context) else null }
    var welcomeAvailable by remember { mutableStateOf(false) }
    var welcomeChecked by remember { mutableStateOf(!moneyEnabled) }
    var newUserRewardDismissed by rememberSaveable { mutableStateOf(false) }
    var newUserFlightAmount by remember { mutableStateOf<Long?>(null) }
    var newUserFlightStart by remember { mutableStateOf<Rect?>(null) }
    val discoverVisible = current.key == TAB_KEY_DISCOVER && top == null && !inPip
    LaunchedEffect(discoverVisible) {
        if (!discoverVisible) {
            newUserFlightAmount = null
            newUserFlightStart = null
        }
    }
    val balanceBadgeAnchor = remember { BalanceBadgeAnchor() }
    LaunchedEffect(rewardCenter, networkReadyForRewards, launchRewardsAllowed) {
        if (rewardCenter == null || !networkReadyForRewards || !launchRewardsAllowed) return@LaunchedEffect
        welcomeAvailable = rewardCenter.welcomeAvailable()
        welcomeChecked = true
    }
    val mainNativeAdEnabled = !moneyEnabled || (welcomeChecked && (!welcomeAvailable || newUserRewardDismissed))

    LaunchedEffect(shortcutListKind) {
        shortcutListKind?.let { kind ->
            val route = AppRoute.DramaList(kind)
            if (backStack.lastOrNull() != route) {
                backStack = backStack + route
            }
            onShortcutListConsumed()
        }
    }

    LaunchedEffect(pushDestination) {
        when (pushDestination) {
            PushDestination.HOME -> {
                backStack = emptyList()
                selectTab(TAB_KEY_DISCOVER)
                onPushDestinationConsumed()
            }
            PushDestination.TASKS -> {
                backStack = emptyList()
                selectTab(TAB_KEY_TASKS)
                onPushDestinationConsumed()
            }
            null -> Unit
        }
    }

    // 首页首次引导（Figma 2575-9，仅巴西：SpecialWithdrawGate 统一开关）：新人奖励弹框流程了结后、
    // 首页列表有内容时展示一次，盖住整个主框架（含底部 Tab 栏）。页内条件与第一张卡片定位由
    // DiscoverScreen 经 [LocalHomeGuideController] 提交；展示即持久化标记，点引导层任意位置都开播并关闭。
    val guideStore = remember(context) { GuideStore.get(context) }
    val specialWithdrawPromo = specialWithdrawEnabled()
    val newUserRewardSettled = welcomeChecked && (!welcomeAvailable || newUserRewardDismissed) &&
        newUserFlightAmount == null && rewardClaimFlow.dialog == null && !rewardClaimFlow.busy
    val anyFullscreenAdShowing = fullscreenAdShowing || playerOpeningAdShowing || playbackBackHomeInterstitialShowing
    // 只有顶层允许展示时才让发现页定位、滚动，避免在其他页面或弹窗背后改变列表位置。
    val homeGuideController = remember(guideStore, specialWithdrawPromo) {
        if (moneyEnabled && specialWithdrawPromo) HomeGuideController(guideStore) else null
    }?.takeIf {
        !it.dismissed && launchRewardsAllowed && newUserRewardSettled && discoverVisible &&
            !anyFullscreenAdShowing && okSpinSession == null && exitRetentionPrompt == null
    }
    val homeGuideRequest = homeGuideController?.request
    LaunchedEffect(homeGuideRequest != null) {
        if (homeGuideRequest != null) guideStore.markHomeGuideShown()
    }

    CompositionLocalProvider(
        LocalMoneyEnabled provides moneyEnabled,
        LocalAppNavigator provides navigator,
        LocalFullscreenAdShowing provides anyFullscreenAdShowing,
        LocalOverlayVisible provides (top != null || okSpinSession != null),
        LocalPipEnabledState provides pipEnabledState,
        LocalQualityState provides qualityState,
        LocalSubtitleEnabledState provides subtitleEnabledState,
        LocalHomeTreasureChestController provides treasureChestController,
        LocalRewardClaimFlow provides rewardClaimFlow,
        LocalWalletActions provides walletActions,
        LocalRewardTimeGate provides rewardTimeGate,
        LocalBalanceBadgeAnchor provides balanceBadgeAnchor,
        LocalHomeGuideController provides homeGuideController,
        LocalSelectTab provides { key -> selectTab(key) },
        LocalHomeRefreshTick provides homeRefreshTick,
    ) {
        Box(Modifier.fillMaxSize()) {
            fun exitApp() {
                exitRetentionPrompt = null
                context.findActivity()?.finish()
            }

            BackHandler(enabled = top == null && okSpinSession == null && exitRetentionPrompt == null && !inPip) {
                val controller = exitRetentionController
                if (!moneyEnabled || controller == null) {
                    exitApp()
                } else {
                    exitRetentionPrompt = controller.buildPrompt(
                        chestState = treasureChestController?.state,
                        formatAmount = currency::formatCompact,
                        formatTierAmount = currency::formatTierAmount,
                    )
                }
            }

            Scaffold(
                // 首页首次引导展示期间，整个主框架（含底部 Tab 栏）轻微模糊（Android 12+ 生效，低版本仅有引导层压暗）。
                modifier = if (homeGuideRequest != null) Modifier.blur(2.dp) else Modifier,
                containerColor = BackgroundBlack,
                // 自己处理系统栏 inset：内容区延伸到状态栏后面，底部栏单独处理导航栏 inset
                contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (!inPip) {
                        BottomBar(
                            tabs = tabs,
                            selectedKey = current.key,
                            onSelect = { key -> selectTab(key) },
                            nativeAdEnabled = mainNativeAdEnabled,
                        )
                    }
                },
            ) { innerPadding ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(BackgroundBlack)
                        .padding(innerPadding),
                ) {
                    tabs
                        .filter { it.key in renderedKeys }
                        .forEach { tab ->
                            val active = tab.key == current.key
                            stateHolder.SaveableStateProvider(tab.key) {
                                CompositionLocalProvider(LocalTabVisible provides active) {
                                    Box(Modifier.cachedTabPage(active)) {
                                        tab.content()
                                    }
                                }
                            }
                        }
                }
            }

            // 全屏 overlay（盖住底部 Tab 栏）：只渲染栈顶；返回键出栈。
            if (top != null) {
                BackHandler { backFromOverlay() }
                // 用「栈深 + 路由编码」作 key，让每个栈层的页面状态独立保存、返回时复原。
                val overlayKey = "overlay-${backStack.lastIndex}-${top.encode().joinToString("/")}"
                Box(
                    Modifier
                        .fillMaxSize()
                        .blockUnderlyingTouches(),
                ) {
                    overlayStateHolder.SaveableStateProvider(overlayKey) {
                        when (top) {
                            is AppRoute.DramaList -> DramaListScreen(
                                kind = top.kind,
                                onBack = { navigator.back() },
                            )
                            is AppRoute.Player -> PlayerScreen(
                                dramaId = top.dramaId,
                                startEpisode = top.startEpisode,
                                source = top.source,
                                onBack = { backFromOverlay() },
                            )
                            is AppRoute.DramaDetail -> DramaDetailScreen(
                                dramaId = top.dramaId,
                                onBack = { navigator.back() },
                            )
                            is AppRoute.Search -> SearchScreen(
                                revealOrigin = top.revealOriginX?.let { x ->
                                    top.revealOriginY?.let { y -> Offset(x, y) }
                                },
                                source = top.source,
                                onBack = { navigator.back() },
                            )
                            is AppRoute.Withdraw -> WithdrawScreen(
                                onBack = { navigator.back() },
                                onOpenRecords = { navigator.openWithdrawRecords() },
                                onOpenForYou = if (tabs.any { it.key == TAB_KEY_FOR_YOU }) {
                                    {
                                        backStack = emptyList()
                                        selectTab(TAB_KEY_FOR_YOU)
                                    }
                                } else null,
                                onContinueWatching = {
                                    val playerIndex = backStack.indexOfLast { it is AppRoute.Player }
                                    if (playerIndex >= 0) {
                                        backStack = backStack.take(playerIndex + 1)
                                    } else {
                                        backStack = emptyList()
                                        selectTab(TAB_KEY_DISCOVER)
                                    }
                                },
                            )
                            is AppRoute.WithdrawRecords -> {
                                val entries by wallet.entries.collectAsState(initial = null)
                                WithdrawRecordsScreen(
                                    onBack = { navigator.back() },
                                    showRewardsFirst = top.rewardsFirst,
                                    rewards = entries,
                                    canDouble = { entry -> walletConfig != null && canDouble(entry, currency.market) },
                                    onDouble = { entry -> rewardClaimFlow.double(entry, "reward_history") },
                                )
                            }
                            AppRoute.CashPool -> {
                                val repository = remember(context) { CashPoolRepository.get(context) }
                                var openingPlayer by remember { mutableStateOf(false) }
                                var settlingPrize by remember { mutableStateOf(false) }
                                CashPoolScreen(
                                    deferPeriodRefresh = settlingPrize,
                                    onBack = { navigator.back() },
                                    onContinueWatching = {
                                        if (!openingPlayer) {
                                            openingPlayer = true
                                            val locale = currency.language.dramaLocale()
                                            val market = currency.market
                                            scope.launch {
                                                try {
                                                    val target = resolveContinueWatchingTarget(locale)
                                                    if (backStack.lastOrNull() != AppRoute.CashPool || market.key != AppMarket.current().key ||
                                                        CoinEconomyConfigManager.current()?.cashPool?.poolAmount(market.key) == null) return@launch
                                                    if (target != null) navigator.openPlayer(target.dramaId, target.episode, "cash_prize_pool")
                                                    else toast(R.string.reward_activity_unavailable)
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    CoreLogger.w("CashPool: playback target unavailable market=${market.key}", error)
                                                    toast(R.string.reward_activity_unavailable)
                                                } finally {
                                                    openingPlayer = false
                                                }
                                            }
                                        }
                                    },
                                    onClaimTask = { task ->
                                        val market = currency.market
                                        scope.launch {
                                            if (rewardClaimFlow.busy || rewardClaimFlow.dialog != null) return@launch
                                            try {
                                                val claim = repository.prepareTaskClaim(market, task) ?: return@launch
                                                if (claim.coins == 0L) {
                                                    repository.claimTask(market, claim, withAd = false)
                                                } else {
                                                    rewardClaimFlow.claim(claim.id, market, report = false) { withAd ->
                                                        repository.claimTask(market, claim, withAd)?.receipt
                                                    }
                                                }
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (error: Exception) {
                                                CoreLogger.w("CashPool: task claim failed task=$task market=${market.key}", error)
                                                toast(R.string.reward_claim_error)
                                            }
                                        }
                                    },
                                    onClaimPrize = { periodId ->
                                        if (!settlingPrize && !rewardClaimFlow.busy && rewardClaimFlow.dialog == null) {
                                            settlingPrize = true
                                            val market = currency.market
                                            scope.launch {
                                                var receiptVisible = false
                                                try {
                                                    val receipt = repository.claimPrize(market, periodId) ?: return@launch
                                                    rewardClaimFlow.present(receipt) { settlingPrize = false }
                                                    receiptVisible = true
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    CoreLogger.w("CashPool: claim failed period=$periodId market=${market.key}", error)
                                                    toast(R.string.reward_claim_error)
                                                } finally {
                                                    if (!receiptVisible) settlingPrize = false
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 首页首次引导层：盖住 Scaffold（含底部 Tab 栏与原生广告条）。
            // 点任意位置都直接开播高亮短剧并关闭引导；返回键不允许关闭。
            homeGuideRequest?.let { request ->
                HomeFirstGuideOverlay(
                    request = request,
                    onOpenCard = {
                        homeGuideController.dismiss()
                        ReelPerksAnalytics.contentClick(
                            dramaId = request.drama.id,
                            contentType = ReelPerksAnalytics.ContentType.CARD,
                            sourcePage = ReelPerksAnalytics.Page.DISCOVER,
                            position = 0,
                        )
                        navigator.openPlayer(
                            dramaId = request.drama.id,
                            source = ReelPerksAnalytics.PlaySource.CARD,
                        )
                    },
                )
            }

            val welcomeAmount = walletConfig?.rewards?.welcome
            if (welcomeAmount != null && welcomeAvailable && !newUserRewardDismissed && launchRewardsAllowed) {
                val language = LocalAppLanguage.current.contentTag
                NewUserRewardDialog(
                    amount = welcomeAmount.toDouble(),
                    texts = rememberNewUserRewardTexts(showEpisodeHint = specialWithdrawPromo),
                    formatAmount = { coinCount(it.toLong(), language) },
                    onClaim = { start ->
                        newUserRewardDismissed = true
                        val market = currency.market
                        rewardClaimFlow.claim("welcome", market) {
                            rewardCenter?.grantWelcome(welcomeAmount, System.currentTimeMillis(), market)?.also {
                                welcomeAvailable = false
                                if (discoverVisible) {
                                    newUserFlightStart = start
                                    newUserFlightAmount = welcomeAmount
                                }
                                ReelPerksAnalytics.newUserRewardGrant(welcomeAmount)
                            }
                        }
                    },
                    onDismiss = { newUserRewardDismissed = true },
                )
            }
            newUserFlightAmount?.takeIf { discoverVisible }?.let { amount ->
                val language = LocalAppLanguage.current.contentTag
                NewUserRewardFlightOverlay(
                    amount = amount.toDouble(), startBounds = newUserFlightStart,
                    formatAmount = { coinCount(it.toLong(), language) },
                    onFinished = { newUserFlightAmount = null; newUserFlightStart = null },
                )
            }
            okSpinSession?.let { session ->
                OkSpinWebScreen(session) { returned ->
                    if (okSpinSession?.id == returned.id) {
                        okSpinSession = null
                        scope.launch {
                            try {
                                val result = OkSpinRepository.get(context).finish(returned)
                                result.receipt?.let { rewardClaimFlow.present(it) }
                                val message = when (result.outcome) {
                                    OkSpinOutcome.DAILY_LIMIT -> R.string.reward_okspin_daily_limit
                                    OkSpinOutcome.INSUFFICIENT_PLAY_TIME -> R.string.reward_okspin_insufficient_time
                                    OkSpinOutcome.UNAVAILABLE ->
                                        R.string.reward_activity_unavailable.takeIf { returned.timer.everLoaded }
                                    OkSpinOutcome.QUALIFIED,
                                    OkSpinOutcome.DUPLICATE,
                                    OkSpinOutcome.LAUNCH_FAIL,
                                    OkSpinOutcome.INSUFFICIENT_PLAY_TIME_NO_QUOTA -> null
                                }
                                message?.let(::toast)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                CoreLogger.w("OkSpin: settlement failed adSessionId=${returned.id}", error)
                                if (returned.timer.everLoaded) toast(R.string.reward_claim_error)
                            }
                        }
                    }
                }
            }
            if (newUserFlightAmount == null) RewardClaimFlowHost(rewardClaimFlow)
            WalletSpinHost(walletActions)

            exitRetentionPrompt?.let { prompt ->
                ExitRetentionDialog(
                    prompt = prompt,
                    onShow = {
                        ReelPerksAnalytics.exitInterceptShow(prompt.interceptScene)
                    },
                    onDismiss = { exitRetentionPrompt = null },
                    onBack = ::exitApp,
                    onExitClick = {
                        ReelPerksAnalytics.exitInterceptActionClick(
                            ReelPerksAnalytics.ExitInterceptAction.EXIT,
                        )
                        exitApp()
                    },
                    onPrimary = {
                        val actionType = when (prompt.primaryAction) {
                            ExitRetentionPrimaryAction.WatchDrama ->
                                ReelPerksAnalytics.ExitInterceptAction.WATCH_DRAMA
                            ExitRetentionPrimaryAction.GoToTask ->
                                ReelPerksAnalytics.ExitInterceptAction.GO_TASK
                            ExitRetentionPrimaryAction.ClaimTreasure ->
                                ReelPerksAnalytics.ExitInterceptAction.CLAIM_TREASURE
                            ExitRetentionPrimaryAction.OpenWithdraw ->
                                ReelPerksAnalytics.ExitInterceptAction.WITHDRAW_NOW
                        }
                        ReelPerksAnalytics.exitInterceptActionClick(actionType)
                        when (prompt.primaryAction) {
                            ExitRetentionPrimaryAction.WatchDrama -> {
                                exitRetentionPrompt = null
                                val locale = currency.language.dramaLocale()
                                scope.launch {
                                    val target = try {
                                        resolveContinueWatchingTarget(locale)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        CoreLogger.w("ExitRetention: playback target unavailable", error)
                                        null
                                    }
                                    if (target != null) {
                                        navigator.openPlayer(
                                            dramaId = target.dramaId,
                                            startEpisode = target.episode,
                                            source = ReelPerksAnalytics.PlaySource.BANNER,
                                        )
                                    } else {
                                        selectTab(TAB_KEY_DISCOVER)
                                    }
                                }
                            }
                            ExitRetentionPrimaryAction.GoToTask -> {
                                exitRetentionPrompt = null
                                selectTab(TAB_KEY_TASKS)
                            }
                            ExitRetentionPrimaryAction.ClaimTreasure -> {
                                exitRetentionPrompt = null
                                treasureChestController?.let { chest ->
                                    claimChest(rewardClaimFlow, chest, currency.market)
                                }
                            }
                            ExitRetentionPrimaryAction.OpenWithdraw -> {
                                exitRetentionPrompt = null
                                navigator.openWithdraw()
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * 已访问 Tab 常驻在组合树里；非当前 Tab 保持完整尺寸测量，但放到父容器外并透明，
 * 这样 remember/LaunchedEffect/播放器实例不被销毁，也不会拦截当前页点击。
 */
private fun Modifier.cachedTabPage(active: Boolean): Modifier = this
    .fillMaxSize()
    .zIndex(if (active) 1f else 0f)
    .graphicsLayer { alpha = if (active) 1f else 0f }
    .clipToBounds()
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            val hiddenX = placeable.width + 1
            placeable.placeRelative(x = if (active) 0 else hiddenX, y = 0)
        }
    }

/**
 * 全屏 overlay 自身也要参与 pointer hit test；否则 overlay 的视觉空白处没有命中目标时，
 * 点击会落到下面常驻的 Tab 页面（例如首页 Banner）。
 */
private fun Modifier.blockUnderlyingTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent()
        }
    }
}
