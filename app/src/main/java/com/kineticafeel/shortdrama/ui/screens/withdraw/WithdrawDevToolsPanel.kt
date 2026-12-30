package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.ad.AdSourceController
import com.kineticafeel.shortdrama.ui.components.MainAdBarDebug
import com.kineticafeel.push.PushDebugSettings
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.InterstitialAdDebugSwitches
import com.kineticafeel.shortdrama.config.EpisodeAdDebugSettings
import com.kineticafeel.shortdrama.config.EpisodeAdType
import com.kineticafeel.shortdrama.config.PlaybackSpeedDebugSettings
import com.kineticafeel.shortdrama.config.ResidentNotificationConfig
import com.kineticafeel.shortdrama.config.ResidentNotificationMode
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.UserChannelDebugController
import com.kineticafeel.shortdrama.data.economy.AdRevenueStore
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.data.economy.DevWithdrawalRefundResult
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.economy.TaskProgressRepository
import com.kineticafeel.shortdrama.data.economy.WithdrawalRepository
import com.kineticafeel.shortdrama.floating.FloatingPermissionController
import com.kineticafeel.shortdrama.pushintegration.RetentionAlarmDebugController
import com.kineticafeel.shortdrama.ui.components.AppSwitch
import com.kineticafeel.shortdrama.ui.components.formatCashBalance
import com.kineticafeel.shortdrama.ui.components.walletCoinNumber
import com.kineticafeel.shortdrama.ui.network.NetworkDebugSwitches
import com.kineticafeel.shortdrama.ui.network.RewardTimeDebugSwitches
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.screens.player.speedLabel
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.corekit.core.controller.ChannelUserController

/* ----------------------------- 开发工具（仅 dev 渠道，由 Profile 页入口唤出） ----------------------------- */

/** 开发工具单步增量（仅 dev）。广告收益和现金余额均为基准美元。 */
private const val DEV_AD_REVENUE_STEP = 0.1
private const val DEV_BALANCE_STEP = 50.0
private const val DEV_COIN_STEP = 5_000L
private const val DEV_PANEL_ENTER_DURATION_MILLIS = 320

private val DevPanelBg = Color(0xFF1C1618)         // 面板底（比卡片更深，凸显「浮层」）
private val DevRowBg = Color(0xFF332627)           // 单行底
private val DevAccent = Color(0xFF35D6A4)          // dev 专属强调色（薄荷绿，刻意区别于线上配色）
private val DevAccentText = Color(0xFF06241B)      // 强调按钮上的文字（深绿近黑）
private val DevDecBg = Color(0xFF3A3A46)           // 减号按钮底（中性灰，与加号区分：加=增、减=改回）
private val DevDecText = Color(0xFFE6E6EE)         // 减号按钮文字（浅灰白）
private val DevLabelGray = Color(0xFFBFBFC8)       // 行内小标题
private val DevValueGold = Color(0xFFFED001)       // 实时值（金色，沿用提现页强调金）

/**
 * 「开发工具」浮层（仅 SHOW_LOG 渠道，由 Profile 页菜单入口唤出）。**自包含**：自行获取经济单例、
 * 读取实时值、执行写入——调用方只管显隐。金额写入走与真实用户操作一致的单例 store / 仓库
 * （[AdRevenueStore.add] / [BalanceStore.add]）；门槛进度模拟累计观看集数，
 * 因此提现页的广告收益 / 余额 / 观看进度会实时联动。
 *
 *  - 广告收益：统一 +$0.1（广告内部以美元计、巴西仅 UI 换算，这里不做按钮换算）；
 *  - 金币余额：每次调整 5000，最低为 0，不产生流水；
 *  - 余额：+$50（基准美元；按钮文案在巴西按汇率展示成 R$，与页面余额口径一致，加的仍是 $50 基准）；
 *  - 累计观看剧集：+1 / -1 调试观看计数（不影响播放或奖励状态，仅调试特殊档门槛）。
 *
 * 广告收益、金币余额和现金余额实时更新。
 *
 * @param controller 提供实时广告收益 [WithdrawController.adRevenue] 与特殊档门槛进度
 * [WithdrawController.watchedEpisodes]。
 * @param onDismiss  关闭面板（点空白处 / ✕）。
 */
@Composable
internal fun WithdrawDevToolsPanel(
    controller: WithdrawController,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    // 面板最大高度上限：控制在屏幕 60%，内容超出即在面板内滚动（面板整体保持矮、不占满屏）。
    val maxPanelHeight = LocalConfiguration.current.screenHeightDp.dp * 0.6f
    val currency = LocalCurrencyController.current
    val scope = rememberCoroutineScope()
    val adRevenueStore = remember { AdRevenueStore.get(context) }
    val balanceStore = remember { BalanceStore.get(context) }
    val wallet = remember { RewardWallet.get(context) }
    val taskProgress = remember { TaskProgressRepository.get(context) }
    val withdrawalRepository = remember { WithdrawalRepository.get(context) }
    var isRefundingSnapshot by remember { mutableStateOf(false) }
    val userChannel by DramaContentChannelController.channel.collectAsState()
    var adSlotSwitchEffective by remember {
        mutableStateOf(InterstitialAdDebugSwitches.isAdSlotSwitchEffective(context))
    }
    var appOpenAdEnabled by remember { mutableStateOf(InterstitialAdDebugSwitches.isAppOpenEnabled(context)) }
    var rewardAdEnabled by remember { mutableStateOf(InterstitialAdDebugSwitches.isRewardEnabled(context)) }
    var episodeAdEnabled by remember { mutableStateOf(InterstitialAdDebugSwitches.isEpisodeEnabled(context)) }
    var forYouSwipeAdEnabled by remember { mutableStateOf(InterstitialAdDebugSwitches.isForYouSwipeEnabled(context)) }
    var checkInAdEnabled by remember { mutableStateOf(InterstitialAdDebugSwitches.isCheckInEnabled(context)) }
    var playbackBackHomeAdEnabled by remember {
        mutableStateOf(InterstitialAdDebugSwitches.isPlaybackBackHomeEnabled(context))
    }
    var uninstallAdEnabled by remember {
        mutableStateOf(InterstitialAdDebugSwitches.isUninstallEnabled(context))
    }
    var networkCheckEnabled by remember { mutableStateOf(NetworkDebugSwitches.isRemoteNetworkCheckEnabled(context)) }
    var remoteTimeCheckEnabled by remember { mutableStateOf(RewardTimeDebugSwitches.isRemoteTimeCheckEnabled(context)) }
    var currentAdSource by remember { mutableStateOf(AdSourceController.getCurrentSource()) }
    var showAdSourceDialog by remember { mutableStateOf(false) }
    var episodeAdTypeOverride by remember {
        mutableStateOf(EpisodeAdDebugSettings.getTypeOverride(context))
    }
    var showEpisodeAdTypeDialog by remember { mutableStateOf(false) }
    val speedDebugSettings = remember(context) { PlaybackSpeedDebugSettings.get(context) }
    val speedOverride by speedDebugSettings.speedOverride.collectAsState()
    var showPlaybackSpeedDialog by remember { mutableStateOf(false) }
    var pushIntervalSeconds by remember {
        mutableStateOf(PushDebugSettings.effectiveMinIntervalSeconds(context))
    }
    var pushIntervalOverridden by remember {
        mutableStateOf(PushDebugSettings.minIntervalOverrideSeconds(context) != null)
    }
    var showPushIntervalDialog by remember { mutableStateOf(false) }
    val residentMode by ResidentNotificationConfig.mode.collectAsState()
    var residentOverride by remember { mutableStateOf(ResidentNotificationConfig.debugOverride()) }
    var showResidentModeDialog by remember { mutableStateOf(false) }
    val floatingReminder = remember(context) { FloatingPermissionController.reminders(context) }
    var floatingDelay by remember(floatingReminder) { mutableStateOf(floatingReminder.delayMillis()) }
    var floatingStatus by remember(floatingReminder) { mutableStateOf(floatingReminder.debugStatus()) }
    var showFloatingDelayDialog by remember { mutableStateOf(false) }
    val floatingExactPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        floatingStatus = floatingReminder.debugStatus()
    }
    var pendingRetentionAlarmHours by rememberSaveable { mutableIntStateOf(0) }

    fun armRetentionAlarm(hours: Int) {
        val armed = RetentionAlarmDebugController.arm(context, hours)
        Toast.makeText(
            context,
            if (armed) {
                "${hours}h 召回闹钟已待命，请切到后台后再修改系统时间"
            } else {
                "召回闹钟待命失败"
            },
            Toast.LENGTH_LONG,
        ).show()
    }

    val exactAlarmPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val hours = pendingRetentionAlarmHours
        pendingRetentionAlarmHours = 0
        if (hours <= 0) return@rememberLauncherForActivityResult
        if (RetentionAlarmDebugController.canScheduleExactAlarms(context)) {
            armRetentionAlarm(hours)
        } else {
            Toast.makeText(context, "未获得精准闹钟权限", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestRetentionAlarm(hours: Int) {
        if (RetentionAlarmDebugController.canScheduleExactAlarms(context)) {
            armRetentionAlarm(hours)
            return
        }
        val permissionIntent = RetentionAlarmDebugController.permissionIntent(context)
        if (permissionIntent == null) {
            Toast.makeText(context, "当前系统无法申请精准闹钟权限", Toast.LENGTH_SHORT).show()
            return
        }
        pendingRetentionAlarmHours = hours
        runCatching { exactAlarmPermissionLauncher.launch(permissionIntent) }
            .onFailure {
                pendingRetentionAlarmHours = 0
                Toast.makeText(context, "无法打开精准闹钟权限页面", Toast.LENGTH_SHORT).show()
            }
    }

    fun setAllSwitches(enabled: Boolean) {
        adSlotSwitchEffective = enabled
        appOpenAdEnabled = enabled
        rewardAdEnabled = enabled
        episodeAdEnabled = enabled
        forYouSwipeAdEnabled = enabled
        checkInAdEnabled = enabled
        playbackBackHomeAdEnabled = enabled
        uninstallAdEnabled = enabled
        networkCheckEnabled = enabled
        remoteTimeCheckEnabled = enabled
        InterstitialAdDebugSwitches.setAdSlotSwitchEffective(context, enabled)
        InterstitialAdDebugSwitches.setAppOpenEnabled(context, enabled)
        InterstitialAdDebugSwitches.setRewardEnabled(context, enabled)
        InterstitialAdDebugSwitches.setEpisodeEnabled(context, enabled)
        InterstitialAdDebugSwitches.setForYouSwipeEnabled(context, enabled)
        InterstitialAdDebugSwitches.setCheckInEnabled(context, enabled)
        InterstitialAdDebugSwitches.setPlaybackBackHomeEnabled(context, enabled)
        InterstitialAdDebugSwitches.setUninstallEnabled(context, enabled)
        NetworkDebugSwitches.setRemoteNetworkCheckEnabled(context, enabled)
        RewardTimeDebugSwitches.setRemoteTimeCheckEnabled(context, enabled)
    }
    // 余额走自己的 collect，保证面板内实时刷新（与提现页同一单例 / 同一 Room 流）。
    val cashMicros by balanceStore.cashMicros.collectAsState(initial = null)
    val coins by wallet.coins.collectAsState(initial = 0L)
    val taskCounters by taskProgress.observeCounters().collectAsState(initial = emptyList())
    val totalWatchedEpisodes = taskCounters
        .firstOrNull { it.taskId == TaskProgressRepository.TASK_TOTAL_DRAMA }
        ?.count
        ?.coerceAtLeast(0)
        ?: 0
    val enterProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = DEV_PANEL_ENTER_DURATION_MILLIS,
                easing = FastOutSlowInEasing,
            ),
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.60f * enterProgress.value)) // 半透明遮罩
            .noRippleClickable(onClick = onDismiss), // 点空白处关闭
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer {
                    val progress = enterProgress.value
                    alpha = progress
                    translationY = (1f - progress) * 72.dp.toPx()
                    scaleX = 0.98f + progress * 0.02f
                    scaleY = 0.985f + progress * 0.015f
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(DevPanelBg)
                .heightIn(max = maxPanelHeight)
                .noRippleClickable(onClick = {})    // 吃掉点击，避免穿透到遮罩误关
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🛠 Dev Tools", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "✕",
                    color = Color(0xFF9A9AA6),
                    fontSize = 18.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PayoutReportDevToolsSection()

                DevSectionTitle("本地数据模拟")
                DevToolRow(
                    label = "广告收益（USD）",
                    value = "$%.4f".format(Locale.US, controller.adRevenue),
                    incLabel = "+ $0.1",
                    onInc = { scope.launch { adRevenueStore.add(DEV_AD_REVENUE_STEP) } },
                    decLabel = "− $0.1",
                    onDec = { scope.launch { adRevenueStore.deduct(DEV_AD_REVENUE_STEP) } },
                )
                DevToolRow(
                    label = "金币余额",
                    compactActions = true,
                    value = walletCoinNumber(coins),
                    incLabel = "+ $DEV_COIN_STEP",
                    onInc = { scope.launch { wallet.devAdjustCoins(DEV_COIN_STEP) } },
                    decLabel = "− $DEV_COIN_STEP",
                    onDec = { scope.launch { wallet.devAdjustCoins(-DEV_COIN_STEP) } },
                )
                DevToolRow(
                    label = "现金余额",
                    compactActions = true,
                    value = formatCashBalance(cashMicros ?: 0L, currency.market),
                    incLabel = "+ " + currency.formatAbbreviated(DEV_BALANCE_STEP),
                    onInc = { scope.launch { balanceStore.add(DEV_BALANCE_STEP) } },
                    decLabel = "− " + currency.formatAbbreviated(DEV_BALANCE_STEP),
                    onDec = { scope.launch { balanceStore.deduct(DEV_BALANCE_STEP) } },
                )
                DevToolRow(
                    label = "累计观看剧集（当前已观看 $totalWatchedEpisodes 集）",
                    value = "门槛有效 ${controller.watchedEpisodes} 集",
                    incLabel = "+ 1",
                    onInc = { scope.launch { taskProgress.devIncreaseEpisodesWatched(1) } },
                    decLabel = "− 1",
                    onDec = { scope.launch { taskProgress.devDecreaseEpisodesWatched(1) } },
                )
                DevAdSwitchRow(
                    label = "用户渠道",
                    description = if (userChannel == ChannelUserController.UserChannelType.PAID) {
                        "当前：买量；切换会触发已有渠道回调"
                    } else {
                        "当前：自然量；切换会触发已有渠道回调"
                    },
                    checked = userChannel == ChannelUserController.UserChannelType.PAID,
                    onCheckedChange = UserChannelDebugController::setPaid,
                )

                if (BuildConfig.SHOW_LOG) {
                    DevActionRow(
                        label = "返还上一次提现快照",
                        description = "本地模拟姓名失败，返还最近一笔巴西真实 API 提现。每笔仅返还一次，已到账订单不处理。",
                        actionLabel = if (isRefundingSnapshot) "返还中…" else "返还",
                        enabled = !isRefundingSnapshot,
                        onClick = {
                            if (!isRefundingSnapshot) {
                                isRefundingSnapshot = true
                                scope.launch {
                                    try {
                                        val message = when (withdrawalRepository.devRefundLatestSnapshot()) {
                                            DevWithdrawalRefundResult.REFUNDED -> "返还成功"
                                            DevWithdrawalRefundResult.NO_SNAPSHOT -> "暂无可返还快照，请先在巴西走一次真实 API 提现"
                                            DevWithdrawalRefundResult.ALREADY_REFUNDED -> "上一次提现快照已返还，请先在巴西再走一次真实 API 提现"
                                            DevWithdrawalRefundResult.ALREADY_CREDITED -> "上一次提现已到账，不能返还"
                                            DevWithdrawalRefundResult.DISABLED -> "仅开发工具可用"
                                            DevWithdrawalRefundResult.FAILED -> "返还失败，请重试"
                                        }
                                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "返还失败，请重试", Toast.LENGTH_LONG).show()
                                    } finally {
                                        isRefundingSnapshot = false
                                    }
                                }
                            }
                        },
                    )
                }

                DevSectionTitle("悬浮窗调试")
                DevActionRow(
                    label = "后台提醒延时",
                    description = "当前：${if (floatingDelay == 20_000L) "20 秒" else "${floatingDelay / 60_000} 分钟"}。" +
                        "默认 30 分钟，下次退后台生效。\n$floatingStatus",
                    actionLabel = "设置",
                    onClick = {
                        floatingStatus = floatingReminder.debugStatus()
                        showFloatingDelayDialog = true
                    },
                )
                if (BuildConfig.FLAVOR == "dev") {
                    DevActionRow(
                        label = "精准闹钟权限",
                        description = "已授权用精准闹钟，未授权自动使用非精准闹钟，实际触发可能被系统推迟。",
                        actionLabel = "授权",
                        onClick = {
                            val intent = RetentionAlarmDebugController.permissionIntent(context)
                            if (intent == null) {
                                Toast.makeText(context, "当前系统无需单独授权", Toast.LENGTH_SHORT).show()
                            } else {
                                runCatching { floatingExactPermissionLauncher.launch(intent) }
                                    .onFailure { Toast.makeText(context, "无法打开精准闹钟设置", Toast.LENGTH_SHORT).show() }
                            }
                        },
                    )
                }
                DevActionRow(
                    label = "悬浮窗关闭冷却",
                    description = "清除连续关闭次数和 24 小时 / 7 天冷却，便于重复测试。仍需满足画中画、通知模式及授权条件。",
                    actionLabel = "清理",
                    onClick = {
                        floatingReminder.resetDebugCooldown()
                        floatingStatus = floatingReminder.debugStatus()
                    },
                )

                DevSectionTitle("推送调试")
                DevActionRow(
                    label = "常驻通知栏 A/B",
                    description = "当前：${residentMode.wireValue} / $residentMode（${if (residentOverride == null) "跟随线上" else "本地覆盖"}）\n" +
                        "resident_notification_mode，默认 playback；withdraw_progress 仅买量渠道生效，无论是否播放均使用共用 mediaPlayback 前台服务；提现提示与首页一致（巴西 / 美国 / 印尼 / 其它）。",
                    actionLabel = "切换",
                    onClick = { showResidentModeDialog = true },
                )
                DevTwoActionRow(
                    label = "FCM 召回精准闹钟",
                    description = "切后台开始真实计时；修改系统时间到触发点",
                    firstLabel = "24h",
                    onFirst = { requestRetentionAlarm(24) },
                    secondLabel = "48h",
                    onSecond = { requestRetentionAlarm(48) },
                )
                DevActionRow(
                    label = "推送间隔（秒）",
                    description = "当前：${pushIntervalSeconds}s（${if (pushIntervalOverridden) "本地覆盖" else "JSON 配置"}）",
                    actionLabel = "修改",
                    onClick = { showPushIntervalDialog = true },
                )
                DevActionRow(
                    label = "推送发送记录",
                    description = "清除冷却、每日次数、召回阶段和 FCM 去重",
                    actionLabel = "清理",
                    onClick = {
                        val cleared = PushDebugSettings.clearDeliveryRecords()
                        Toast.makeText(
                            context,
                            if (cleared) "推送发送记录已清理" else "推送发送记录清理失败",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )

                DevSectionTitle("功能测试")
                DevActionRow(
                    label = "视频播放倍速",
                    description = "当前：${speedOverride?.let(::speedLabel) ?: "跟随播放器"}；推荐页和剧集播放页生效",
                    actionLabel = "选择",
                    onClick = { showPlaybackSpeedDialog = true },
                )
                DevActionRow(
                    label = "广告固定源",
                    description = "当前：" + currentAdSource.name,
                    actionLabel = "选择",
                    onClick = { showAdSourceDialog = true },
                )
                if (BuildConfig.FLAVOR == "dev") {
                    DevActionRow(
                        label = AdPositions.MAIN_NATIVE,
                        description = MainAdBarDebug.format.name,
                        actionLabel = stringResource(R.string.dev_ad_format_cycle),
                        onClick = MainAdBarDebug::next,
                    )
                }
                DevActionRow(
                    label = stringResource(R.string.dev_ads_episode_type),
                    description = "当前：" + episodeAdTypeOverride.displayName(),
                    actionLabel = "选择",
                    onClick = { showEpisodeAdTypeDialog = true },
                )

                DevSectionTitle("功能开关")
                val allSwitchesEnabled = adSlotSwitchEffective &&
                    appOpenAdEnabled &&
                    rewardAdEnabled &&
                    episodeAdEnabled &&
                    forYouSwipeAdEnabled &&
                    checkInAdEnabled &&
                    playbackBackHomeAdEnabled &&
                    uninstallAdEnabled &&
                    networkCheckEnabled &&
                    remoteTimeCheckEnabled
                DevAdSwitchRow(
                    label = "全部开关",
                    description = "统一控制下面所有 Switch 类型项目",
                    checked = allSwitchesEnabled,
                    onCheckedChange = ::setAllSwitches,
                )
                DevAdSwitchRow(
                    label = "在线广告位开关生效",
                    description = "关闭后忽略在线参数 ad_slot_switch",
                    checked = adSlotSwitchEffective,
                    onCheckedChange = { effective ->
                        adSlotSwitchEffective = effective
                        InterstitialAdDebugSwitches.setAdSlotSwitchEffective(context, effective)
                    },
                )
                DevAdSwitchRow(
                    label = "开屏广告",
                    description = AdPositions.APP_OPEN,
                    checked = appOpenAdEnabled,
                    onCheckedChange = { enabled ->
                        appOpenAdEnabled = enabled
                        InterstitialAdDebugSwitches.setAppOpenEnabled(context, enabled)
                    },
                )
                DevAdSwitchRow(
                    label = stringResource(R.string.dev_ads_reward),
                    description = stringResource(R.string.dev_ads_reward_description, AdPositions.REWARD),
                    checked = rewardAdEnabled,
                    onCheckedChange = { enabled ->
                        rewardAdEnabled = enabled
                        InterstitialAdDebugSwitches.setRewardEnabled(context, enabled)
                    },
                )
                DevAdSwitchRow(
                    label = "剧集广告",
                    description = AdPositions.EPISODE,
                    checked = episodeAdEnabled,
                    onCheckedChange = { enabled ->
                        episodeAdEnabled = enabled
                        InterstitialAdDebugSwitches.setEpisodeEnabled(context, enabled)
                    },
                )
                DevAdSwitchRow(
                    label = "For u 滑动广告",
                    description = AdPositions.FOR_YOU_SWIPE,
                    checked = forYouSwipeAdEnabled,
                    onCheckedChange = { enabled ->
                        forYouSwipeAdEnabled = enabled
                        InterstitialAdDebugSwitches.setForYouSwipeEnabled(context, enabled)
                    },
                )
                DevAdSwitchRow(
                    label = "签到广告",
                    description = stringResource(R.string.dev_ads_check_in_description, AdPositions.CHECK_IN),
                    checked = checkInAdEnabled,
                    onCheckedChange = { enabled ->
                        checkInAdEnabled = enabled
                        InterstitialAdDebugSwitches.setCheckInEnabled(context, enabled)
                    },
                )
                DevAdSwitchRow(
                    label = "播放页返回首页广告",
                    description = AdPositions.PLAYBACK_BACK_HOME,
                    checked = playbackBackHomeAdEnabled,
                    onCheckedChange = { enabled ->
                        playbackBackHomeAdEnabled = enabled
                        InterstitialAdDebugSwitches.setPlaybackBackHomeEnabled(context, enabled)
                    },
                )
                DevAdSwitchRow(
                    label = "卸载页面广告",
                    description = AdPositions.UNINSTALL,
                    checked = uninstallAdEnabled,
                    onCheckedChange = { enabled ->
                        uninstallAdEnabled = enabled
                        InterstitialAdDebugSwitches.setUninstallEnabled(context, enabled)
                    },
                )
                DevAdSwitchRow(
                    label = "网络检测",
                    description = "connecttest / generate_204",
                    checked = networkCheckEnabled,
                    onCheckedChange = { enabled ->
                        networkCheckEnabled = enabled
                        NetworkDebugSwitches.setRemoteNetworkCheckEnabled(context, enabled)
                    },
                )
                DevAdSwitchRow(
                    label = "远端时间检测",
                    description = "time.google.com",
                    checked = remoteTimeCheckEnabled,
                    onCheckedChange = { enabled ->
                        remoteTimeCheckEnabled = enabled
                        RewardTimeDebugSwitches.setRemoteTimeCheckEnabled(context, enabled)
                    },
                )
            }
        }
    }

    if (showPlaybackSpeedDialog) {
        DevPlaybackSpeedDialog(
            currentOverride = speedOverride,
            onSelected = {
                speedDebugSettings.setOverride(it)
                showPlaybackSpeedDialog = false
            },
            onDismiss = { showPlaybackSpeedDialog = false },
        )
    }

    if (showAdSourceDialog) {
        DevAdSourceDialog(
            currentSource = currentAdSource,
            onSourceSelected = { source ->
                AdSourceController.setCurrentSource(source)
                currentAdSource = source
                showAdSourceDialog = false
            },
            onDismiss = { showAdSourceDialog = false },
        )
    }

    if (showEpisodeAdTypeDialog) {
        DevEpisodeAdTypeDialog(
            currentOverride = episodeAdTypeOverride,
            onSelected = { type ->
                EpisodeAdDebugSettings.setTypeOverride(context, type)
                episodeAdTypeOverride = type
                showEpisodeAdTypeDialog = false
            },
            onDismiss = { showEpisodeAdTypeDialog = false },
        )
    }

    if (showFloatingDelayDialog) {
        AlertDialog(
            onDismissRequest = { showFloatingDelayDialog = false },
            title = { Text("悬浮窗后台延时") },
            text = {
                Column {
                    listOf(20_000L to "20 秒", 60_000L to "1 分钟", 300_000L to "5 分钟", 1_800_000L to "30 分钟（默认）")
                        .forEach { (delay, label) ->
                            TextButton(onClick = {
                                floatingReminder.setDebugDelay(delay)
                                floatingDelay = floatingReminder.delayMillis()
                                floatingStatus = floatingReminder.debugStatus()
                                showFloatingDelayDialog = false
                            }) { Text(label) }
                        }
                }
            },
            confirmButton = { TextButton(onClick = { showFloatingDelayDialog = false }) { Text("关闭") } },
        )
    }

    if (showResidentModeDialog) {
        AlertDialog(
            onDismissRequest = { showResidentModeDialog = false },
            title = { Text("常驻通知栏模式") },
            text = {
                Column {
                    Text("B 模式仅买量渠道生效；自然量选择 B 不展示。B 无论是否播放均使用与 A 共用的 mediaPlayback 前台服务，不播放静音音频，划掉最近任务后继续保留服务。地区及进度沿用首页右上角提示。")
                    listOf(null, ResidentNotificationMode.A,
                        ResidentNotificationMode.B).forEach { option ->
                        TextButton(onClick = {
                            ResidentNotificationConfig.setDebugOverride(option)
                            residentOverride = option
                            showResidentModeDialog = false
                            if (option == ResidentNotificationMode.B) {
                                Toast.makeText(context, "B 模式仅买量渠道生效；当前：${if (userChannel == ChannelUserController.UserChannelType.PAID) "买量" else "自然量，不展示"}", Toast.LENGTH_LONG).show()
                            }
                        }) {
                            Text(when (option) {
                                null -> "跟随线上（默认 playback）"
                                ResidentNotificationMode.A -> "A · 后台播放控制（playback）"
                                ResidentNotificationMode.B -> "B · 提现进度（withdraw_progress，仅买量）"
                            })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showResidentModeDialog = false }) { Text("关闭") } },
        )
    }

    if (showPushIntervalDialog) {
        DevPushIntervalDialog(
            currentSeconds = pushIntervalSeconds,
            overridden = pushIntervalOverridden,
            onSave = { seconds ->
                PushDebugSettings.setMinIntervalOverrideSeconds(context, seconds)
                pushIntervalSeconds = PushDebugSettings.effectiveMinIntervalSeconds(context)
                pushIntervalOverridden = true
                showPushIntervalDialog = false
            },
            onRestoreJson = {
                PushDebugSettings.setMinIntervalOverrideSeconds(context, null)
                pushIntervalSeconds = PushDebugSettings.effectiveMinIntervalSeconds(context)
                pushIntervalOverridden = false
                showPushIntervalDialog = false
            },
            onDismiss = { showPushIntervalDialog = false },
        )
    }
}

@Composable
private fun DevPlaybackSpeedDialog(
    currentOverride: Float?,
    onSelected: (Float?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DevPanelBg,
        title = { Text("视频播放倍速", color = Color.White) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("选择后立即生效，重启后保留。", color = DevLabelGray, fontSize = 12.sp)
                (listOf<Float?>(null) + PlaybackSpeedDebugSettings.OPTIONS).forEach { option ->
                    val selected = option == currentOverride
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) DevRowBg else Color.Transparent)
                            .clickable { onSelected(option) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { onSelected(option) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = DevAccent,
                                unselectedColor = DevLabelGray,
                            ),
                        )
                        Text(
                            text = option?.let(::speedLabel) ?: "跟随播放器（恢复默认）",
                            color = if (selected) Color.White else DevLabelGray,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = DevAccent) }
        },
    )
}

@Composable
internal fun DevSectionTitle(title: String) {
    Text(
        text = title,
        color = DevAccent,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 2.dp, top = 8.dp),
    )
}

@Composable
private fun DevTwoActionRow(
    label: String,
    description: String,
    firstLabel: String,
    onFirst: () -> Unit,
    secondLabel: String,
    onSecond: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DevRowBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(text = description, color = DevLabelGray, fontSize = 12.sp)
        }
        DevToolButton(text = firstLabel, bg = DevAccent, fg = DevAccentText, onClick = onFirst)
        DevToolButton(text = secondLabel, bg = DevAccent, fg = DevAccentText, onClick = onSecond)
    }
}

@Composable
private fun DevPushIntervalDialog(
    currentSeconds: Long,
    overridden: Boolean,
    onSave: (Long) -> Unit,
    onRestoreJson: () -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember(currentSeconds) { mutableStateOf(currentSeconds.toString()) }
    val parsed = input.toLongOrNull()
    val valid = parsed != null && parsed in
        PushDebugSettings.MIN_INTERVAL_SECONDS..PushDebugSettings.MAX_INTERVAL_SECONDS

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DevPanelBg,
        title = {
            Text("推送间隔（秒）", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { value -> input = value.filter(Char::isDigit).take(5) },
                singleLine = true,
                isError = input.isNotEmpty() && !valid,
                label = { Text("0–86400 秒") },
                supportingText = { Text("0 表示关闭推送冷却；保存后立即生效") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            Row {
                if (overridden) {
                    TextButton(onClick = onRestoreJson) {
                        Text("恢复 JSON", color = DevLabelGray)
                    }
                }
                TextButton(
                    enabled = valid,
                    onClick = { parsed?.let(onSave) },
                ) {
                    Text("保存", color = if (valid) DevAccent else DevLabelGray)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = DevLabelGray)
            }
        },
    )
}

@Composable
private fun DevAdSourceDialog(
    currentSource: AdSourceController.AdSource,
    onSourceSelected: (AdSourceController.AdSource) -> Unit,
    onDismiss: () -> Unit,
) {
    val sources = remember { AdSourceController.getAllSources() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DevPanelBg,
        title = {
            Text("广告固定源", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sources.forEach { source ->
                    val selected = source == currentSource
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) DevRowBg else Color.Transparent)
                            .clickable { onSourceSelected(source) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { onSourceSelected(source) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = DevAccent,
                                unselectedColor = DevLabelGray,
                            ),
                        )
                        Text(
                            text = source.name,
                            color = if (selected) Color.White else DevLabelGray,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = DevAccent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

private fun EpisodeAdType?.displayName(): String = when (this) {
    null -> "跟随在线参数"
    EpisodeAdType.REWARDED -> "激励入口"
    EpisodeAdType.INTERSTITIAL -> "插页入口"
}

@Composable
private fun DevEpisodeAdTypeDialog(
    currentOverride: EpisodeAdType?,
    onSelected: (EpisodeAdType?) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = remember {
        listOf(
            null to "跟随在线参数",
            EpisodeAdType.REWARDED to "激励入口",
            EpisodeAdType.INTERSTITIAL to "插页入口",
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DevPanelBg,
        title = {
            Text(stringResource(R.string.dev_ads_episode_type), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { (type, label) ->
                    val selected = type == currentOverride
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) DevRowBg else Color.Transparent)
                            .clickable { onSelected(type) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { onSelected(type) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = DevAccent,
                                unselectedColor = DevLabelGray,
                            ),
                        )
                        Text(
                            text = label,
                            color = if (selected) Color.White else DevLabelGray,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = DevAccent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun DevActionRow(
    label: String,
    description: String,
    actionLabel: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DevRowBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(text = description, color = DevLabelGray, fontSize = 12.sp)
        }
        DevToolButton(text = actionLabel, bg = DevAccent, fg = DevAccentText, onClick = onClick, enabled = enabled)
    }
}

@Composable
private fun DevAdSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DevRowBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 广告位说明可换行，开关始终保留完整宽度。
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(text = description, color = DevLabelGray, fontSize = 12.sp)
        }
        AppSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DevToolRow(
    label: String,
    value: String,
    incLabel: String,
    onInc: () -> Unit,
    decLabel: String,
    onDec: () -> Unit,
    compactActions: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DevRowBg)
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = if (compactActions) Modifier.weight(1f).padding(end = 8.dp) else Modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = label, color = DevLabelGray, fontSize = 12.sp)
            Text(text = value, color = DevValueGold, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DevToolButton(text = decLabel, bg = DevDecBg, fg = DevDecText, onClick = onDec, compact = compactActions)
            DevToolButton(text = incLabel, bg = DevAccent, fg = DevAccentText, onClick = onInc, compact = compactActions)
        }
    }
}

@Composable
private fun DevToolButton(text: String, bg: Color, fg: Color, onClick: () -> Unit, compact: Boolean = false, enabled: Boolean = true) {
    Text(
        text = text,
        color = fg,
        fontSize = if (compact) 12.sp else 14.sp,
        maxLines = if (compact) 1 else Int.MAX_VALUE,
        softWrap = !compact,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .widthIn(min = if (compact) 48.dp else 56.dp)
            .padding(horizontal = if (compact) 8.dp else 14.dp, vertical = 9.dp),
    )
}
