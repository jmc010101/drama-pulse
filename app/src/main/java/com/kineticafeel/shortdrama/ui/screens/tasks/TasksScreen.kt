package com.kineticafeel.shortdrama.ui.screens.tasks

import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kineticafeel.push.PushPermission
import com.kineticafeel.push.PushPermissionAction
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.config.CheckInType
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.DailyTaskKind
import com.kineticafeel.shortdrama.config.LocalMoneyEnabled
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.CashPoolRepository
import com.kineticafeel.shortdrama.data.economy.CashPoolStatus
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.economy.TaskProgressRepository
import com.kineticafeel.shortdrama.data.economy.rewardBusinessDay
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.LocalWalletActions
import com.kineticafeel.shortdrama.ui.components.WalletBalanceSection
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.coinCount
import com.kineticafeel.shortdrama.ui.components.formatActivityCash
import com.kineticafeel.shortdrama.ui.components.rememberRewardNow
import com.kineticafeel.shortdrama.ui.navigation.LocalOverlayVisible
import com.kineticafeel.shortdrama.floating.LocalFloatingPermissionController
import com.kineticafeel.shortdrama.pushintegration.NotificationPermissionTaskStore
import com.kineticafeel.shortdrama.pushintegration.PushTrackingController
import com.kineticafeel.shortdrama.ui.components.LocalHomeTreasureChestController
import com.kineticafeel.shortdrama.ui.components.HomeTreasureChestButton
import com.kineticafeel.shortdrama.ui.components.LiveEventCard
import com.kineticafeel.shortdrama.ui.components.LocalRewardClaimFlow
import com.kineticafeel.shortdrama.ui.components.RewardCoinIcon
import com.kineticafeel.shortdrama.ui.components.rememberChestClaim
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.screens.PlaceholderScreen
import com.kineticafeel.shortdrama.ui.modifier.enterOnVisible
import com.kineticafeel.shortdrama.ui.modifier.wiggleLoop
import com.kineticafeel.shortdrama.ui.network.LocalRewardTimeGate
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import com.kineticafeel.shortdrama.ui.theme.WhiteAlpha10
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger

/* ----------------------------- 设计稿配色（Tasks 页专属） ----------------------------- */

private val TasksBackground = Color(0xFF060606)
private val TaskCardSurface = Color(0xFF25212C)
private val CheckInCardSurface = Color(0xFF2F2A38)
private val TasksAccent = Color(0xFF8F7CFF)
private val CheckInCashBrush = Brush.verticalGradient(listOf(Color(0xFF362F61), Color(0xFF3B3450)))
private val CheckInUnlockBrush = Brush.verticalGradient(listOf(Color(0xFF6A1AAF), Color(0xFF39144C)))
private val CheckInUnlockBorder = Brush.verticalGradient(listOf(Color(0xFFA16BBA), Color(0xFF5C1890)))
private val CheckInUnlockLabel = Color(0xFFBF30EF)
private val TaskActionBg = Color(0xFF3D3568)
private val ProgressTrackWhite = Color(0x33FFFFFF)

/** 任务页中卡片左右各留 16dp。 */
private val HorizontalMargin = 16.dp

/**
 * 「Tasks」Tab，对齐 Figma 任务页（998:1504）。
 *
 * 结构：顶部双资产余额 + 看广告和活动入口 + 每日签到卡 +
 *      每日任务卡（累计型里程碑任务）+ 右下角宝箱（与 Discover 共用）。
 * 金钱总开关 [LocalMoneyEnabled] 关闭时退回占位页（与 Discover/Profile 同口径）。
 */
@Composable
fun TasksScreen() {
    val tabVisible = LocalTabVisible.current
    TrackReelPerksPage(ReelPerksAnalytics.Page.TASKS, visible = tabVisible)

    if (!LocalMoneyEnabled.current) {
        PlaceholderScreen(title = stringResource(R.string.tab_tasks), iconRes = R.drawable.ic_tasks)
        return
    }

    val context = LocalContext.current
    val currency = LocalCurrencyController.current
    val market = currency.market
    val config by CoinEconomyConfigManager.config.collectAsState()
    val wallet = remember(context) { RewardWallet.get(context) }
    val actions = LocalWalletActions.current
    val navigator = LocalAppNavigator.current
    val covered = LocalOverlayVisible.current
    val claimFlow = LocalRewardClaimFlow.current
    val now = rememberRewardNow()
    val day = rewardBusinessDay(now)
    val opportunities by remember(day, wallet) { wallet.opportunities(day) }.collectAsState(emptyList())
    val lotteryStore = remember { LotteryStore.get(context) }
    val lotteryState by lotteryStore.state.collectAsState(initial = lotteryStore.current())

    val taskController = rememberTaskController()
    val checkInController = rememberCheckInController()
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    val poolConfig = config?.cashPool?.takeIf { it.poolAmount(market.key) != null }
    var poolStatus by remember(market.key) { mutableStateOf<CashPoolStatus?>(null) }
    val poolEnded = poolStatus?.let { it.finalPrize == null && now >= it.endsAtMillis } == true
    LaunchedEffect(poolConfig, market.key, tabVisible, covered, resumed, day, poolEnded) {
        if (poolConfig == null) {
            poolStatus = null
        } else if (tabVisible && !covered && resumed) {
            // 活动尚未开始时没有期次；有期次时按持久化规则展示门槛和奖池。
            poolStatus = CashPoolRepository.get(context).status(market)
        }
    }
    val activities = walletActivityTasks(config, market.key, day, opportunities, poolStatus)
    val showInteractiveAd = activities.showInteractiveAd
    var playBannerVisible by remember(showInteractiveAd) { mutableStateOf(false) }
    var reportedPlayEntry by remember { mutableStateOf(false) }
    LaunchedEffect(tabVisible, resumed, covered, showInteractiveAd, playBannerVisible) {
        if (!tabVisible || !resumed) reportedPlayEntry = false
        else if (showInteractiveAd && !covered && playBannerVisible && !reportedPlayEntry) {
            reportedPlayEntry = true
            ReelPerksAnalytics.walletEvent("interactive_ad_entry_show", emptyMap())
        }
    }
    val permissionTaskStore = remember { NotificationPermissionTaskStore(context) }
    val taskProgress = remember(context) { TaskProgressRepository.get(context) }
    var notificationPermissionGranted by remember { mutableStateOf(PushPermission.isGranted(context)) }
    var notificationTaskCompleted by remember { mutableStateOf(permissionTaskStore.isCompleted()) }
    var awaitingNotificationSettingsReturn by rememberSaveable { mutableStateOf(false) }
    var leftForNotificationSettings by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(tabVisible) {
        if (tabVisible) {
            PushTrackingController.permissionStatus(
                context = context,
                source = PushTrackingController.PermissionSource.TASK_TAB,
            )
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        PushTrackingController.permissionResult(
            context = context,
            source = PushTrackingController.PermissionSource.TASK_TAB,
            granted = granted,
        )
        PushTrackingController.permissionStatus(
            context = context,
            source = PushTrackingController.PermissionSource.TASK_TAB,
        )
        notificationPermissionGranted = PushPermission.isGranted(context)
        if (!granted || !notificationPermissionGranted) permissionTaskStore.clearPending()
        CoreLogger.d("Rewards: permission result id=task:notification_permission:0 source=task_tab " +
            "route=system granted=$granted active=$notificationPermissionGranted")
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (awaitingNotificationSettingsReturn) {
                        leftForNotificationSettings = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    notificationPermissionGranted = PushPermission.isGranted(context)
                    // 本页确实离开后才认作从设置返回，原有曝光和状态埋点继续上报。
                    if (awaitingNotificationSettingsReturn && leftForNotificationSettings) {
                        PushTrackingController.permissionSettingsOpened(
                            context = context,
                            source = PushTrackingController.PermissionSource.TASK_TAB,
                        )
                        PushTrackingController.permissionStatus(
                            context = context,
                            source = PushTrackingController.PermissionSource.SETTINGS_RETURN,
                        )
                        if (!notificationPermissionGranted) permissionTaskStore.clearPending()
                        CoreLogger.d("Rewards: permission result id=task:notification_permission:0 source=task_tab " +
                            "route=settings active=$notificationPermissionGranted")
                        awaitingNotificationSettingsReturn = false
                        leftForNotificationSettings = false
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val floatingPermission = LocalFloatingPermissionController.current
    val canCompleteFloating = floatingPermission?.canCompleteTask == true

    suspend fun updatePermissionProgress(taskId: String, isAuthorized: () -> Boolean) {
        try {
            taskProgress.markPermissionGranted(taskId, isAuthorized)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            CoreLogger.w("Rewards: permission progress failed id=task:$taskId:0", error)
        }
    }

    // 系统回调和设置返回只记录达标。Room 更新后任务按钮切到「领取」。
    LaunchedEffect(resumed, notificationPermissionGranted, awaitingNotificationSettingsReturn, notificationTaskCompleted) {
        if (resumed && notificationPermissionGranted && !awaitingNotificationSettingsReturn &&
            !notificationTaskCompleted && permissionTaskStore.isPending()) {
            updatePermissionProgress(TaskProgressRepository.TASK_NOTIFICATION_PERMISSION) {
                permissionTaskStore.isPending() && !permissionTaskStore.isCompleted() && PushPermission.isGranted(context)
            }
        }
    }
    LaunchedEffect(resumed, canCompleteFloating) {
        if (resumed && floatingPermission != null && canCompleteFloating) {
            updatePermissionProgress(TaskProgressRepository.TASK_FLOATING_PERMISSION) {
                floatingPermission.canCompleteTask && Settings.canDrawOverlays(context)
            }
        }
    }

    // 抽奖：弹框由本页托管，lotteryVisible 控制显隐。第二天 / 第七天签到（unlock 项）自动拉起。
    val lotteryController = rememberLotteryController()
    var lotteryVisible by remember { mutableStateOf(false) }
    var lotterySourceDay by remember { mutableStateOf<Int?>(null) }
    var day7PromoVisible by remember { mutableStateOf(false) }
    var reopenDay2Lottery by rememberSaveable { mutableStateOf(false) }
    var reopenDay7Lottery by rememberSaveable { mutableStateOf(false) }
    fun canReopenLottery(sourceDay: Int): Boolean = when (sourceDay) {
        2 -> reopenDay2Lottery
        7 -> reopenDay7Lottery
        else -> false
    }
    fun setLotteryReopenable(sourceDay: Int?, reopenable: Boolean) {
        when (sourceDay) {
            2 -> reopenDay2Lottery = reopenable
            7 -> reopenDay7Lottery = reopenable
        }
    }
    fun openCheckInLottery(sourceDay: Int) {
        lotterySourceDay = sourceDay
        lotteryVisible = true
    }

    // 签到后保留旧版的抽奖重开、打钩和 D7 预告流程。
    val pendingDrawDay: Int? = run {
        if (!checkInController.signedToday) return@run null
        val signedDay = checkInController.days.lastOrNull { it.status == CheckInStatus.SIGNED } ?: return@run null
        signedDay.day.takeIf { signedDay.type == CheckInType.UNLOCK && canReopenLottery(it) }
    }
    val todayResolved = checkInController.signedToday && pendingDrawDay == null
    val rewardTimeGate = LocalRewardTimeGate.current
    val scrollState = rememberScrollState()
    val chest = LocalHomeTreasureChestController.current
    val chestVisible = chest?.state?.isVisible == true

    val checkInScope = rememberCoroutineScope()
    var reminderVisible by remember { mutableStateOf(false) }
    // 切进 Tasks 时先对齐「今天」：跨天（尤其 App 后台改系统日期再回来）后据此重算
    // signedToday / days，否则会沿用旧值（误判今天已签），提醒框不弹、列表显示昨天进度。
    LaunchedEffect(tabVisible, day, checkInController) {
        if (tabVisible) checkInController.refreshToday()
    }
    // 签到成功后收起提醒。关入场框未抽时，下一次回 Tasks 再提醒。
    LaunchedEffect(tabVisible, checkInController.signedToday, checkInController.days.isEmpty()) {
        val shouldShow = tabVisible &&
            checkInController.days.isNotEmpty() &&
            !todayResolved &&
            !lotteryVisible &&
            !day7PromoVisible
        // 仅在「由隐变显」的那一刻上报一次曝光，避免重组 / 同一次弹框重复计数。
        if (shouldShow && !reminderVisible) {
            ReelPerksAnalytics.checkInReminderShow(
                claimableDay = pendingDrawDay ?: checkInController.nextClaimableDay,
                streak = checkInController.streak,
                isDrawDay = pendingDrawDay != null || checkInController.nextIsDrawDay,
                trigger = ReelPerksAnalytics.CheckInTrigger.ENTER_TASKS,
            )
        }
        reminderVisible = shouldShow
    }

    val onCheckInNow: () -> Unit = {
        reminderVisible = false
        val pending = pendingDrawDay
        ReelPerksAnalytics.checkInReminderClick(
            action = if (pending != null) {
                ReelPerksAnalytics.CheckInReminderAction.REOPEN_LOTTERY
            } else {
                ReelPerksAnalytics.CheckInReminderAction.CHECK_IN
            },
            claimableDay = pending ?: checkInController.nextClaimableDay,
            streak = checkInController.streak,
            trigger = ReelPerksAnalytics.CheckInTrigger.ENTER_TASKS,
        )
        if (pending != null) {
            // 今天已签、抽奖日未抽过：直接重开抽奖，不再重复签到 / 放广告。
            checkInScope.launch {
                if (!rewardTimeGate.ensureReady()) return@launch
                openCheckInLottery(pending)
            }
        } else {
            checkInScope.launch {
                if (!rewardTimeGate.ensureReady()) return@launch
                val expectedDay = rewardBusinessDay(System.currentTimeMillis())
                var drawDay: Int? = null
                claimFlow?.claim(
                    id = "check_in:$expectedDay", market = market, position = AdPositions.CHECK_IN,
                    onDismiss = { drawDay?.let(::openCheckInLottery) },
                ) { _ ->
                    checkInController.autoCheckInToday(expectedDay)?.also { signed ->
                        drawDay = signed.day.takeIf { signed.draw }
                        ReelPerksAnalytics.checkIn(
                            day = signed.day,
                            checkInType = if (signed.draw) ReelPerksAnalytics.CheckInType.UNLOCK else "coin",
                            amount = if (signed.draw) 0.0 else signed.receipt.entry.amount.toDouble(),
                            streak = signed.streak,
                            trigger = ReelPerksAnalytics.CheckInTrigger.ENTER_TASKS,
                        )
                    }?.receipt
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(TasksBackground),
    ) {
        Image(
            painter = painterResource(R.drawable.tasks_background),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxWidth()
                .height(384.dp),
        )

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(scrollState),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = HorizontalMargin).heightIn(min = 61.dp)
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.tab_tasks), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(20.dp))
                        .background(WhiteAlpha10)
                        .noRippleClickable { navigator.openRewardHistory() }
                        .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.reward_wallet_history), color = Color.White, fontSize = 13.sp, lineHeight = 15.sp)
                    Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(15.dp), tint = Color.White)
                }
            }
            WalletBalanceSection("tasks", Modifier.padding(horizontal = HorizontalMargin))
            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier.padding(horizontal = HorizontalMargin),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                WatchAdsEarnCard(
                    rewards = config?.rewards?.watchAdsEarnCash.orEmpty(),
                    wallet = wallet,
                    day = day,
                    market = market,
                    doublingEnabled = config?.doublingEnabled == true,
                    tabVisible = tabVisible,
                    resumed = resumed,
                    covered = covered,
                )
                activities.pool?.let { pool ->
                    CashPoolEntryBanner(
                        poolAmount = formatActivityCash(pool.poolAmount, market, 10_000),
                        participants = pool.participants,
                        expectedPrize = formatActivityCash(pool.entryPrize(market.currencyDecimals), market, 10_000),
                        onClick = navigator::openCashPool,
                    )
                }
                activities.spin?.let { spin ->
                    WalletActivityBanner(WalletActivityKind.SPIN, { actions?.openSpin(market) }, showDot = spin.available > 0)
                }
                if (showInteractiveAd) {
                    WalletActivityBanner(WalletActivityKind.OKSPIN, navigator::openInteractiveAd,
                        modifier = Modifier.onGloballyPositioned { playBannerVisible = !it.boundsInWindow().isEmpty })
                }
                if (lotteryState.drawn && checkInController.streak < checkInController.days.size) {
                    LiveEventCard(playing = tabVisible, tasksStyle = true)
                }
                DailyCheckInCard(
                    controller = checkInController,
                    // 点「未签到的可签格」直接触发签到（同弹框「Check in now」：插页广告 → 签到）。
                    onClaimableClick = onCheckInNow,
                    // 签到日是抽奖日但还没真正抽过：该日不打钩、保持高亮可点，点它重开抽奖。
                    pendingDrawDay = pendingDrawDay,
                    // 只允许点「自动弹出后未抽、按返回关闭」的 day2/day7 入口重开。
                    canOpenUnlockItem = ::canReopenLottery,
                    onUnlockItemClick = ::openCheckInLottery,
                )
                DailyTasksCard(
                    tasks = taskController.tasks,
                    permissionTasks = buildList {
                        if (!notificationTaskCompleted) {
                            taskController.permissionTask(
                                DailyTaskKind.NOTIFICATION_PERMISSION, canEnable = !notificationPermissionGranted,
                            )?.let(::add)
                        }
                        if (floatingPermission != null && floatingPermission.featureEnabled && !floatingPermission.taskCompleted) {
                            taskController.permissionTask(
                                DailyTaskKind.FLOATING_PERMISSION, canEnable = floatingPermission.showTask,
                            )?.let(::add)
                        }
                    },
                    onEnableFloatingReminders = { floatingPermission?.openSettings(fromTask = true) },
                    onEnableNotifications = {
                        val route = PushPermission.taskAction(context)
                        CoreLogger.d("Rewards: permission requested id=task:notification_permission:0 source=task_tab route=$route")
                        when (route) {
                            PushPermissionAction.REQUEST_SYSTEM -> {
                                permissionTaskStore.markStarted()
                                PushTrackingController.permissionDialogShown(context, PushTrackingController.PermissionSource.TASK_TAB)
                                notificationPermissionLauncher.launch(PushPermission.runtimePermission)
                            }
                            PushPermissionAction.OPEN_SETTINGS -> {
                                // 沿用旧版通知拒绝次数门槛，到达上限后打开系统设置。
                                permissionTaskStore.markStarted()
                                PushTrackingController.permissionDialogShown(context, PushTrackingController.PermissionSource.TASK_TAB)
                                leftForNotificationSettings = false
                                awaitingNotificationSettingsReturn = true
                                try {
                                    PushPermission.openSettings(context)
                                } catch (error: Exception) {
                                    awaitingNotificationSettingsReturn = false
                                    permissionTaskStore.clearPending()
                                    CoreLogger.w("Rewards: permission settings unavailable id=task:notification_permission:0", error)
                                }
                            }
                            PushPermissionAction.NONE -> notificationPermissionGranted = PushPermission.isGranted(context)
                        }
                    },
                    onClaim = { task ->
                        checkInScope.launch {
                            val claim = taskController.prepareClaim(task.id) ?: return@launch
                            // 权限和累计任务共用普通插屏，失败时按点击时的金币配置继续结算基础奖励。
                            claimFlow?.claim(claim.id, market) {
                                val receipt = taskController.claim(claim, market) ?: return@claim null
                                // 金币与已领档位提交后，再收起授权流程的本地标记。
                                when (claim.taskId) {
                                    TaskProgressRepository.TASK_NOTIFICATION_PERMISSION -> {
                                        permissionTaskStore.markCompleted()
                                        notificationTaskCompleted = true
                                    }
                                    TaskProgressRepository.TASK_FLOATING_PERMISSION -> floatingPermission?.markTaskCompleted()
                                }
                                receipt
                            }
                        }
                    },
                )
            }

            // 底部留白：有悬浮宝箱（右下角约 96dp 高）时留足空间避免盖住最后一个任务；
            // 宝箱抽数用完隐藏后只留常规底距。
            Spacer(Modifier.height(if (chestVisible) 98.dp else 12.dp))
        }

        // 右下角宝箱：与 Discover 共用 MainScreen 提供的同一控制器。
        if (chest != null && chestVisible) {
            HomeTreasureChestButton(
                state = chest.state,
                scrollState = scrollState,
                onClaim = rememberChestClaim(chest),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 18.dp),
            )
        }
    }

    // 抽奖弹框：仅在 Tasks 为当前可见 tab 时渲染（Dialog 是独立窗口，会无视缓存页的 alpha/位移；
    // 不 gate 会在其它 tab 之上弹出）。入场态可按返回键收起，跑灯 / 结果框不可中途关闭——见 LotteryDialogHost。
    if (lotteryVisible && tabVisible) {
        LotteryDialogHost(
            controller = lotteryController,
            source = when (lotterySourceDay) {
                2 -> ReelPerksAnalytics.LotterySource.CHECK_IN_DAY2
                7 -> ReelPerksAnalytics.LotterySource.CHECK_IN_DAY7
                else -> ReelPerksAnalytics.LotterySource.DEV_REPLAY
            },
            onClose = {
                setLotteryReopenable(lotterySourceDay, true)
                lotteryVisible = false
                lotterySourceDay = null
            },
            onResultConfirmed = {
                val shouldShowDay7Promo = lotterySourceDay == 2
                setLotteryReopenable(lotterySourceDay, false)
                lotteryVisible = false
                lotterySourceDay = null
                if (shouldShowDay7Promo) {
                    day7PromoVisible = true
                }
            },
        )
    }

    if (day7PromoVisible && tabVisible) {
        Day7PromoDialog(onGotIt = { day7PromoVisible = false })
    }

    // 签到提醒弹框：仅在 Tasks 可见时渲染（Dialog 独立窗口，不 gate 会浮在其它 tab 之上）。
    // 返回键 / 关闭 X → 收起；「Check in now」→ 未签则「广告 → 签到」，抽奖日未抽则重开抽奖。
    if (reminderVisible && tabVisible) {
        CheckInReminderDialog(
            days = checkInController.days,
            // 抽奖日未抽 → 高亮该抽奖日；否则高亮今天可签那格。
            claimableDay = pendingDrawDay ?: checkInController.nextClaimableDay,
            // 抽奖日未抽：该日虽已签到，但提醒框里不打钩（真正抽过才覆盖）。
            pendingDrawDay = pendingDrawDay,
            onCheckIn = onCheckInNow,
            onDismiss = {
                ReelPerksAnalytics.checkInReminderDismiss(
                    claimableDay = pendingDrawDay ?: checkInController.nextClaimableDay,
                    streak = checkInController.streak,
                    dismissMethod = ReelPerksAnalytics.CheckInReminderDismiss.CLOSE,
                )
                reminderVisible = false
            },
        )
    }
}

/* ----------------------------- 每日签到卡 ----------------------------- */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DailyCheckInCard(
    controller: CheckInController,
    onClaimableClick: () -> Unit,
    pendingDrawDay: Int?,
    canOpenUnlockItem: (Int) -> Boolean,
    onUnlockItemClick: (Int) -> Unit,
) {
    val days = controller.days
    if (days.isEmpty()) return
    val claimableDay = controller.nextClaimableDay

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CheckInCardSurface)
            .padding(horizontal = 16.dp)
            .padding(top = 18.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 长译文时将连续签到天数移到下一行。
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                modifier = Modifier.padding(end = 12.dp).align(Alignment.CenterVertically),
                text = stringResource(R.string.tasks_daily_check_in),
                color = Color.White,
                fontSize = 16.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
            )
            val streak = controller.streak
            val streakText = stringResource(R.string.tasks_day_streak, streak)
            val numberStr = stringResource(R.string.tasks_streak_count, streak)
            val numberAt = streakText.indexOf(numberStr)
            Text(
                modifier = Modifier.align(Alignment.CenterVertically),
                text = buildAnnotatedString {
                    if (numberAt >= 0) {
                        append(streakText.substring(0, numberAt))
                        withStyle(SpanStyle(color = TasksAccent, fontSize = 16.sp)) { append(numberStr) }
                        append(streakText.substring(numberAt + numberStr.length))
                    } else {
                        append(streakText)
                    }
                },
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 19.sp,
            )
        }

        // 七天等分可用宽度，长金额在格内缩放。
        // unlock 项（第二天 / 第七天）只有在已签到且 canOpenUnlockItem 允许时可点，
        // 用于重开「未抽即返回」的机会。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            days.forEachIndexed { index, day ->
                val isPendingDraw = day.day == pendingDrawDay
                val itemClick: (() -> Unit)? = when {
                    // 当前可签的那一格（未签）→ 点它直接触发签到（插页广告 → 签到）。
                    day.day == claimableDay && day.status != CheckInStatus.SIGNED -> onClaimableClick
                    // 已签的 day2/day7 且允许重开（含 pendingDraw）→ 点它重开抽奖。
                    day.type == CheckInType.UNLOCK &&
                        day.status == CheckInStatus.SIGNED &&
                        canOpenUnlockItem(day.day) -> {
                        { onUnlockItemClick(day.day) }
                    }
                    else -> null
                }
                CheckInDayItem(
                    modifier = Modifier.weight(1f),
                    state = day,
                    onClick = itemClick,
                    colIndex = index,
                    // 可签那格、或抽奖日未抽那格，都晃动吸引点击。
                    wiggle = day.day == claimableDay || isPendingDraw,
                    // 抽奖日未真正抽过：即便已签，也不打钩（真正抽过才覆盖打钩）。
                    suppressSigned = isPendingDraw,
                )
            }
        }
        val canCheckIn = claimableDay > 0 || pendingDrawDay != null
        Box(
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (canCheckIn) Color(0xFF7059FA) else TaskActionBg)
                .then(if (canCheckIn) Modifier.noRippleClickable(onClick = onClaimableClick) else Modifier)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.tasks_check_in_button),
                color = Color.White.copy(alpha = if (canCheckIn) 1f else 0.7f),
                fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun CheckInDayItem(
    state: CheckInDayUiState,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    colIndex: Int = 0,
    wiggle: Boolean = false,
    // true 时即便已签也不叠打钩遮罩（抽奖日「已签到但未真正抽过」）。
    suppressSigned: Boolean = false,
) {
    val language = LocalAppLanguage.current.contentTag
    val isUnlock = state.type == CheckInType.UNLOCK
    val isSigned = state.status == CheckInStatus.SIGNED && !suppressSigned
    val coinContentAlpha = if (isSigned && !isUnlock) 0.5f else 1f

    val bg = if (isUnlock) CheckInUnlockBrush else CheckInCashBrush
    val labelColor = when {
        isUnlock -> CheckInUnlockLabel
        isSigned -> Color(0xFF828282)
        else -> TextPrimary
    }
    val amountColor = when {
        isUnlock -> CheckInUnlockLabel
        isSigned -> Color(0xFFECC958)
        else -> Color(0xFFC1B02F)
    }
    val shape = RoundedCornerShape(8.dp)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        // 进入页面时按列号自左而右逐个「淡入 + 上浮」入场（复用通用 enterOnVisible）。
        modifier = modifier.enterOnVisible(colIndex = colIndex),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // 已签的礼盒格整体变淡，金币格只淡化内容，保留原有渐变。
                .alpha(if (isSigned && isUnlock) 0.5f else 1f)
                .clip(shape)
                .background(bg)
                .then(if (isUnlock) Modifier.border(1.dp, CheckInUnlockBorder, shape) else Modifier)
                .then(if (onClick != null) Modifier.noRippleClickable(onClick = onClick) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(vertical = 9.dp).alpha(coinContentAlpha),
            ) {
                // 当前可签那一格（wiggle）图标持续「铃铛式」晃动，吸引用户点开签到弹框。
                Box(
                    modifier = Modifier.size(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(if (isUnlock) R.drawable.tasks_gift else R.drawable.reward_coin_stack),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp).scale(if (isUnlock) 1.12f else 1f).wiggleLoop(active = wiggle),
                        // 已签金币在完成勾下方再淡一层。
                        alpha = coinContentAlpha,
                        contentScale = ContentScale.Fit,
                    )
                    if (isSigned) {
                        Image(painterResource(R.drawable.tasks_complete), null, Modifier.size(16.dp))
                    }
                }
                CompositionLocalProvider(
                    LocalTextStyle provides TextStyle(
                        lineHeight = 14.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                ) {
                    FittedAmountText(
                        text = stringResource(if (isUnlock) R.string.tasks_check_in_unlock else R.string.reward_coin_label),
                        color = labelColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        textAlign = TextAlign.Center,
                    )
                    FittedAmountText(
                        text = coinCount(state.amount, language),
                        color = amountColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        ProvideTextStyle(TextStyle(lineHeight = 16.sp)) {
            FittedAmountText(
                text = stringResource(R.string.tasks_check_in_day, state.day),
                color = Color.White.copy(alpha = if (isSigned) 0.5f else 1f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/* ----------------------------- 每日任务卡 ----------------------------- */

@Composable
private fun DailyTasksCard(
    tasks: List<TaskItemUiState>,
    permissionTasks: List<TaskItemUiState>,
    onEnableFloatingReminders: () -> Unit,
    onEnableNotifications: () -> Unit,
    onClaim: (TaskItemUiState) -> Unit,
) {
    if (tasks.isEmpty() && permissionTasks.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(TaskCardSurface)
            .padding(horizontal = 16.dp)
            .padding(top = 18.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            text = stringResource(R.string.reward_task_list),
            color = Color.White,
            fontSize = 16.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
        )
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            tasks.forEach { task ->
                TaskRow(task) { onClaim(task) }
            }
            permissionTasks.forEach { task ->
                TaskRow(task) {
                    when (task.action) {
                        TaskAction.ENABLE_NOTIFICATIONS -> onEnableNotifications()
                        TaskAction.ENABLE_FLOATING_REMINDERS -> onEnableFloatingReminders()
                        TaskAction.CLAIM -> onClaim(task)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskRow(task: TaskItemUiState, onAction: () -> Unit) {
    val iconScale = when (task.id) {
        "notification_permission", "floating_permission", "box_reward" -> 1f
        else -> 1.42f
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(24.dp).clipToBounds(), contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(taskIconRes(task.id)),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    },
                    contentScale = ContentScale.Fit,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = task.description, color = Color.White, fontSize = 13.sp, lineHeight = 15.sp)
                TaskProgressBar(progress = task.progress)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text("${task.currentCount}/${task.target}", color = TextSecondary, fontSize = 11.sp, lineHeight = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        RewardCoinIcon(Modifier.size(12.dp))
                        Text("+${coinCount(task.rewardCoins, LocalAppLanguage.current.contentTag)}", color = Color(0xFFFCBF17),
                            fontSize = 11.sp, lineHeight = 13.sp)
                    }
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        TaskActionButton(
            text = stringResource(if (task.action == TaskAction.CLAIM) R.string.tasks_claim else R.string.tasks_enable_notifications),
            clickable = task.claimable,
            onClick = onAction,
        )
    }
}

@Composable
private fun TaskProgressBar(progress: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(100))
            .background(ProgressTrackWhite),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress)
                .height(3.dp)
                .clip(RoundedCornerShape(100))
                .background(Color.White),
        )
    }
}

/**
 * 累计和权限任务达标后可领。插屏返回后先提交金币和档位，再展示到账弹窗。
 */
@Composable
private fun TaskActionButton(
    text: String,
    clickable: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.widthIn(min = 77.dp, max = 100.dp),
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(TaskActionBg)
            .then(if (clickable) Modifier.noRippleClickable(onClick = onClick) else Modifier)
            .heightIn(min = 31.dp)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            textAlign = TextAlign.Center,
            // 未达标置灰：文字降到半透明白，与可领取的亮白区分。
            color = if (clickable) Color.White else Color.White.copy(alpha = 0.7f),
            fontSize = 13.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun taskIconRes(taskId: String): Int = when (taskId) {
    "notification_permission" -> R.drawable.tasks_notification
    "floating_permission" -> R.drawable.task_floating_permission
    "total_drama" -> R.drawable.tasks_watch
    "unlock_drama" -> R.drawable.tasks_watch
    "box_reward" -> R.drawable.tasks_chest
    else -> R.drawable.tasks_watch
}
