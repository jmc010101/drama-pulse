package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.config.WithdrawNoticeConfig
import com.kineticafeel.shortdrama.config.WithdrawProof
import com.kineticafeel.shortdrama.config.WithdrawProofReceiptLabels
import com.kineticafeel.shortdrama.config.WithdrawProofsConfigLoader
import com.kineticafeel.shortdrama.config.WithdrawTier
import kotlinx.coroutines.launch
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.LiveEventCard
import com.kineticafeel.shortdrama.ui.components.formatCashBalance
import com.kineticafeel.shortdrama.ui.modifier.enterCascade
import com.kineticafeel.shortdrama.ui.modifier.popIn
import com.kineticafeel.shortdrama.ui.modifier.rememberEnterPlay
import com.kineticafeel.shortdrama.ui.modifier.shimmerLoop
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.BadgeOrange
import com.kineticafeel.shortdrama.ui.theme.BadgePink
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/* ----------------------------- 设计稿配色（提现页专属） ----------------------------- */

private val CardSurface = Color(0xFF1A1A24)        // 档位 / 卡片底色
private val SelectedCardBg = Color(0xFF221F33)     // 选中档位底
private val SelectedCardBorder = Color(0xFF7D69FF)
private val SpecialCardBg = Color(0xFF221D27)      // 特殊档未选中底
private val SpecialCardBorder = Color(0xFF514575)  // 特殊档未选中描边
private val LockedCardBg = Color(0xFF3F2B28)       // 签到门槛锁定档位底
private val LockedRing = Color(0xFFFFC400)         // 锁定档位外圈 + 「Day N Unlock」角标底
private val LockedBadgeText = Color(0xFF060606)    // 「Day N Unlock」角标文字（近黑）
private val WithdrawGold = Color(0xFFFED001)       // 余额 / 门槛高亮金额
private val TierProgressTrack = Color(0xFF76767C)  // 特殊档观看进度底轨
private val TierFlowLight = Color(0xFFFFE9C7)      // 进度条流动掠光（与开屏页同口径）
private val TierBoltGlow = Color(0xFF9BDBFF)       // 满档雷电外发光（电光蓝）
private val TierBoltCore = Color(0xFFFFFFFF)       // 满档雷电芯（白）
private val PaymentLabel = Color(0xFFBFBFBF)       // "Payment Method" 标题
private val PixSelectedBg = Color(0xFF221F33)      // 选中支付方式底
private val RecordGray = Color(0xFF999999)         // 顶栏 "Record"
private val WithdrawBackground = Color(0xFF060606)
private val WithdrawAccent = Color(0xFF7059FA)
private val ContinueWatchingBg = Color(0xFF2A273B)
private val ContinueWatchingAccent = Color(0xFF604DF6)
private val DisabledButton = Color(0x807059FA)     // 立即提现置灰底
private val DisabledButtonText = Color(0x80FFFFFF) // 立即提现置灰文字
private val LiveEventBody = Color(0xFFECE5E4)

/** 页面左右统一外边距（与设计稿 16 对齐）。 */
private val HorizontalMargin = 16.dp

/** 档位网格列数（设计稿为 3 列）。 */
private const val GridColumns = 3

/* ----------------------------- 入场动画 ----------------------------- */

/**
 * 档位网格起始 order（顶栏=0、余额=1，网格自 2 起按对角线波及）。
 * 入场动画本身用通用的 [com.kineticafeel.shortdrama.ui.modifier.enterCascade] /
 * [com.kineticafeel.shortdrama.ui.modifier.popIn]（页面打开时整屏级联）。
 */
private const val TierRevealBase = 2

/**
 * 「提现」页 —— 复刻设计稿 1365-886。
 *
 * 结构：返回顶栏（Withdraw / Record）+ 余额 + Live Event 提示 + 档位网格（选中态粉色描边）+
 *      特殊档说明卡 + 支付方式 + 底部 Withdraw Now。
 * 档位来自 [WithdrawController]（内置静态配置 + Firebase 在线覆盖），默认不预选，由用户手动点选。
 * 带连续签到门槛的档位按地区化后的有效门槛校验；角标与锁定视觉跟随有效门槛展示。
 *
 * @param onBack        返回回调（关闭本全屏页）。
 * @param onOpenRecords 打开提现记录页（顶栏「Record」/ 提交成功弹框「Got it」）。
 * @param onOpenForYou  通过特殊档观看说明返回 For You，入口停用时传 null。
 */
@Composable
fun WithdrawScreen(
    onBack: () -> Unit,
    onOpenRecords: () -> Unit,
    onContinueWatching: () -> Unit,
    onOpenForYou: (() -> Unit)?,
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val currency = LocalCurrencyController.current
    val scope = rememberCoroutineScope()

    val controller = rememberWithdrawController()
    val showRewardHint by WithdrawNoticeConfig.rewardHintEnabled.collectAsState()
    TrackReelPerksPage(ReelPerksAnalytics.Page.WITHDRAW)
    LaunchedEffect(controller) { controller.reportTierViewOnce() }
    // 真实出款市场使用独立凭证，其他市场使用公共列表并优先展示本国凭证。
    val proofMarket = currency.market
    val proofsConfig = remember(context, appLanguage, proofMarket) {
        WithdrawProofsConfigLoader.load(context, appLanguage, proofMarket)
    }
    val balanceStore = remember { BalanceStore.get(context) }
    val cashMicros by balanceStore.cashMicros.collectAsState(initial = null)
    // 余额展示与钱包共用取整口径，提现校验仍使用未取整的账本金额。
    LaunchedEffect(cashMicros) { controller.onBalanceChanged(cashMicros?.div(1_000_000.0)) }
    val selectedTier = controller.selectedTier

    fun startWithdraw() {
        scope.launch {
            when (val gate = controller.tryStartWithdraw()) {
                is WithdrawGate.BlockedThreshold ->
                    Toast.makeText(
                        context,
                        context.getString(gate.messageRes, gate.arg),
                        Toast.LENGTH_SHORT,
                    ).show()
                is WithdrawGate.BlockedBalance ->
                    Toast.makeText(
                        context,
                        context.getString(
                            R.string.withdraw_balance_insufficient,
                            currency.format(gate.shortfall),
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                WithdrawGate.BlockedPostWatchCheckIn -> Unit // 专用失败弹框由 phase 驱动
                WithdrawGate.BlockedLifetimeLimit -> Toast.makeText(
                    context, R.string.withdraw_tier_completed, Toast.LENGTH_SHORT,
                ).show()
                WithdrawGate.NeedsAccountDetails -> Unit
                WithdrawGate.Allowed -> Unit // 进入确认 / 改道弹框，由 phase 驱动
            }
        }
    }

    // 入场动画：打开后整屏自上而下级联浮现（只播一次）。触发与时序见通用的 rememberEnterPlay。
    val play = rememberEnterPlay()
    // 背景暖色渐隐：在黑底上淡入，给级联一个柔和的舞台。
    val bgAlpha = remember { Animatable(0f) }
    LaunchedEffect(play) {
        if (play) bgAlpha.animateTo(1f, tween(durationMillis = 620, easing = FastOutSlowInEasing))
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(WithdrawBackground),
    ) {
        // 顶部紫色渐隐背景（延伸到状态栏后面）
        Box(
            Modifier
                .fillMaxWidth()
                .height(360.dp)
                .graphicsLayer { alpha = bgAlpha.value }
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF05031C), Color(0xFF513675)),
                        start = Offset.Zero,
                        end = Offset(1200f, 320f),
                    ),
                )
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.6f to WithdrawBackground,
                        1f to WithdrawBackground,
                    ),
                ),
        )

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            WithdrawTopBar(
                onBack = onBack,
                onRecord = onOpenRecords,
                modifier = Modifier.enterCascade(order = 0, play = play),
            )

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                Spacer(Modifier.height(24.dp))
                BalanceBlock(
                    cashMicros = cashMicros ?: 0L,
                    play = play,
                    modifier = Modifier.enterCascade(order = 1, play = play),
                )
                Spacer(Modifier.height(20.dp))

                Column(
                    modifier = Modifier.padding(horizontal = HorizontalMargin),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    // 活动提示 + 档位网格 + 特殊档说明为一组（设计稿组内间距 18）
                    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        if (controller.showLiveEventBanner) {
                            LiveEventCard(
                                playing = play,
                                modifier = Modifier.enterCascade(order = TierRevealBase, play = play),
                            )
                        }
                        TierGrid(
                            tiers = controller.displayedTiers,
                            selectedIndex = controller.selectedIndex,
                            showCheckInUnlockBadge = controller::shouldShowCheckInUnlockBadge,
                            isWatchWaived = controller::isWatchWaived,
                            isExhausted = controller::isTierExhausted,
                            isLocked = controller::isTierLocked,
                            balance = controller.balance,
                            watchedEpisodes = controller.watchedEpisodes,
                            onSelect = controller::select,
                            play = play,
                        )
                        selectedTier?.let { tier ->
                            val watchWaived = controller.isWatchWaived(tier)
                            val exhausted = controller.isTierExhausted(tier)
                            if (!exhausted && hasWatchRequirement(tier, watchWaived)) {
                                WatchThresholdNoticeCard(
                                    tier = tier,
                                    watchedEpisodes = controller.watchedEpisodes,
                                    watchWaived = watchWaived,
                                    showRewardHint = showRewardHint,
                                    onContinueWatching = onOpenForYou.takeIf {
                                        canContinueWatching(tier, watchWaived, exhausted)
                                    },
                                    modifier = Modifier.enterCascade(
                                        order = 0,
                                        play = play,
                                        durationMs = 160,
                                        staggerMs = 0,
                                    ),
                                )
                            }
                        }
                    }
                    // 绑定过收款账号后，支付方式常驻，方便直接选择下一档；未绑定时选中档位才展开。
                    if (selectedTier != null || controller.currentPaymentAccount != null) {
                        PaymentMethodBlock(
                            modifier = Modifier.enterCascade(
                                order = 0,
                                play = play,
                                durationMs = 160,
                                staggerMs = 0,
                            ),
                        )
                    }
                }

                // 需求：底部「Withdraw Now」默认展示；未选档 / 未绑定收款方式时置灰不可点。
                Spacer(Modifier.height(24.dp))
                WithdrawNowButton(
                    enabled = controller.canWithdraw,
                    onClick = {
                        startWithdraw()
                    },
                    modifier = Modifier
                        .enterCascade(order = TierRevealBase + 7, play = play)
                        .popIn(order = TierRevealBase + 7, play = play, fromScale = 0.85f),
                )

                // 社会证明：跟随在提现操作区之后，未选档时直接承接档位网格，增强提现可信度。
                if (proofsConfig.proofs.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    PaymentProofsBlock(
                        proofs = proofsConfig.proofs,
                        labels = proofsConfig.labels,
                        modifier = Modifier
                            .padding(horizontal = HorizontalMargin)
                            .enterCascade(order = TierRevealBase + 8, play = play),
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }

        // 提现流程弹框：确认 → 提交成功（由 controller.phase 驱动，盖在页面之上）。
        when (val phase = controller.phase) {
            WithdrawPhase.CompleteAccount -> {
                val account = controller.currentPaymentAccount
                LinkPixAccountDialog(
                    paymentMethod = account?.method ?: AppMarket.current().paymentMethod,
                    initial = account,
                    targetOrg = account?.targetOrg ?: IndonesiaTargetOrg.DANA,
                    onConfirm = { updated ->
                        ReelPerksAnalytics.paymentAccountBind(updated, isEdit = true)
                        PaymentAccountStore.get(context).bind(updated)
                        controller.cancelConfirm()
                        startWithdraw()
                    },
                    onDismiss = controller::cancelConfirm,
                )
            }
            is WithdrawPhase.Confirm -> {
                val tier = controller.selectedTier
                val acc = controller.currentPaymentAccount
                if (tier != null && acc != null) {
                    WithdrawConfirmDialog(
                        amount = currency.formatTierAmount(tier.prices, tier.amount),
                        method = controller.paymentMethodLabel,
                        account = acc.keyValue,
                        submitting = controller.isSubmitting,
                        onCancel = { controller.cancelConfirm() },
                        onConfirm = {
                            scope.launch {
                                when (val result = controller.confirm()) {
                                    is WithdrawSubmitResult.Failed ->
                                        Toast.makeText(
                                            context,
                                            result.message,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    WithdrawSubmitResult.BlockedPostWatchCheckIn -> Unit
                                    WithdrawSubmitResult.Submitted -> Unit
                                }
                            }
                        },
                    )
                }
            }
            is WithdrawPhase.ApiSucceeded -> {
                WithdrawSuccessDialog(
                    amount = com.kineticafeel.shortdrama.data.CurrencyFormatter(phase.market)
                        .formatFixed(phase.originalAmount),
                    nextAmount = phase.nextWithdrawal?.let {
                        currency.formatTierAmount(it.tier.prices, it.tier.amount)
                    },
                    remainingEpisodes = phase.nextWithdrawal?.remainingEpisodes ?: 0,
                    onGotIt = controller::dismissSubmitted,
                    onContinueWatching = {
                        controller.dismissSubmitted()
                        onContinueWatching()
                    },
                )
            }
            is WithdrawPhase.Submitted -> {
                WithdrawSubmittedDialog(
                    amountStatus = stringResource(
                        R.string.withdraw_submitted_amount_status,
                        currency.formatTierAmount(phase.prices, phase.amount),
                    ),
                    onGotIt = {
                        // 关闭弹框并打开提现记录页（与顶栏 Record 入口一致）。
                        controller.dismissSubmitted()
                        onOpenRecords()
                    },
                )
            }
            is WithdrawPhase.SuggestUpgrade -> {
                // 改道提示：选 0.1 但 0.3 也满足 → 提示改提更高档。确认切到 0.3 进既有确认框，取消关闭。
                WithdrawUpgradeDialog(
                    higherAmount = currency.formatTierAmount(phase.higher.prices, phase.higher.amount),
                    onConfirm = { controller.acceptSuggestedUpgrade() },
                    onCancel = { controller.dismissSuggestUpgrade() },
                )
            }
            is WithdrawPhase.PostWatchCheckInRequired -> {
                WithdrawPostWatchCheckInDialog(
                    canCheckInToday = phase.canCheckInToday,
                    onGotIt = controller::dismissPostWatchCheckInRequired,
                )
            }
            WithdrawPhase.Idle -> Unit
        }
    }
}

/* ----------------------------- 顶栏 ----------------------------- */

@Composable
private fun WithdrawTopBar(
    onBack: () -> Unit,
    onRecord: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(44.dp),
    ) {
        val interaction = remember { MutableInteractionSource() }
        Icon(
            painter = painterResource(R.drawable.ic_arrow_back),
            contentDescription = stringResource(R.string.cd_back),
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 8.dp)
                .size(40.dp)
                .clickable(interactionSource = interaction, indication = null, onClick = onBack)
                .padding(8.dp),
        )
        Text(
            text = stringResource(R.string.withdraw),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.Center),
        )
        Text(
            text = stringResource(R.string.withdraw_record),
            color = RecordGray,
            fontSize = 14.sp,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = HorizontalMargin)
                .noRippleClickable(onClick = onRecord),
        )
    }
}

/* ----------------------------- 余额 ----------------------------- */

@Composable
private fun BalanceBlock(
    cashMicros: Long,
    play: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = stringResource(R.string.balance_label), color = Color(0xFFFCFBFC), fontSize = 14.sp)
        Text(
            text = formatCashBalance(cashMicros, LocalCurrencyController.current.market),
            color = WithdrawGold,
            fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold,
            // 金色余额是顶部视觉焦点：在级联到达余额区时弹性冒头，比普通淡入更醒目。
            modifier = Modifier.popIn(order = 1, play = play, fromScale = 0.6f),
        )
    }
}

/* ----------------------------- 档位网格 ----------------------------- */

@Composable
private fun TierGrid(
    tiers: List<WithdrawTier>,
    selectedIndex: Int,
    showCheckInUnlockBadge: (WithdrawTier) -> Boolean,
    isWatchWaived: (WithdrawTier) -> Boolean,
    isExhausted: (WithdrawTier) -> Boolean,
    isLocked: (WithdrawTier) -> Boolean,
    balance: Double,
    watchedEpisodes: Int,
    onSelect: (Int) -> Unit,
    play: Boolean,
) {
    val displayTiers = tiers.take(WithdrawController.MAX_DISPLAYED_TIERS)
    if (displayTiers.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        displayTiers.chunked(GridColumns).forEachIndexed { rowIdx, rowTiers ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                rowTiers.forEachIndexed { colIdx, tier ->
                    val index = rowIdx * GridColumns + colIdx
                    val showUnlockBadge = showCheckInUnlockBadge(tier)
                    TierCard(
                        tier = tier,
                        selected = index == selectedIndex,
                        lockedStyle = showUnlockBadge,
                        showUnlockBadge = showUnlockBadge,
                        watchWaived = isWatchWaived(tier),
                        exhausted = isExhausted(tier),
                        withdrawable = !isExhausted(tier) && !isLocked(tier) &&
                            (isWatchWaived(tier) || watchedEpisodes >= tier.threshold.watch) && balance >= tier.amount,
                        balance = balance,
                        watchedEpisodes = watchedEpisodes,
                        // 对角线波及：order 随「行+列」递增，卡片自左上向右下依次浮现。
                        modifier = Modifier
                            .weight(1f)
                            .enterCascade(order = TierRevealBase + rowIdx + colIdx, play = play),
                        onClick = { onSelect(index) },
                    )
                }
                // 末行不足一行时用空位补齐，保证卡片宽度与上方各行一致。
                repeat(GridColumns - rowTiers.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * 单档卡片。已耗尽、选中、可提现、锁定、未选中的特殊档和普通档分别使用对应配色。
 * 选中优先于锁定（用户可点选未解锁档，提现校验时再 toast）。
 */
@Composable
private fun TierCard(
    tier: WithdrawTier,
    selected: Boolean,
    lockedStyle: Boolean,
    showUnlockBadge: Boolean,
    watchWaived: Boolean,
    exhausted: Boolean,
    withdrawable: Boolean,
    balance: Double,
    watchedEpisodes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val currency = LocalCurrencyController.current
    val showWatchRequirement = !exhausted && !withdrawable && hasWatchRequirement(tier, watchWaived)
    val subtitle = if (exhausted) {
        stringResource(R.string.withdraw_tier_completed)
    } else if (withdrawable) {
        stringResource(R.string.withdraw_tap_to_withdraw)
    } else if (showWatchRequirement) {
        when {
            watchWaived -> stringResource(R.string.withdraw_watch_waived_short)
            watchedEpisodes >= tier.threshold.watch -> stringResource(R.string.withdraw_watch_requirement_met)
            else -> stringResource(R.string.withdraw_watch_more_ep_short, tier.threshold.watch - watchedEpisodes)
        }
    } else {
        val toGo = (tier.amount - balance).coerceAtLeast(0.0)
        stringResource(
            R.string.withdraw_to_go,
            if (tier.isSpecial) currency.formatCompact(toGo) else currency.formatAbbreviated(toGo),
        )
    }
    val watchProgress = tierWatchProgress(tier, watchedEpisodes, watchWaived)
    val background = when {
        exhausted -> CardSurface
        selected -> SelectedCardBg
        withdrawable -> Color(0xFF051F36)
        lockedStyle -> LockedCardBg
        tier.isSpecial -> SpecialCardBg
        else -> CardSurface
    }
    val borderColor = when {
        exhausted -> null
        selected -> SelectedCardBorder
        withdrawable -> Color(0xFF7059FA)
        lockedStyle -> LockedRing
        tier.isSpecial -> SpecialCardBorder
        else -> null
    }
    Box(
        modifier = modifier
            .height(100.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .then(
                if (borderColor != null) {
                    Modifier.border(1.dp, borderColor, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                }
            )
            .noRippleClickable { if (!exhausted) onClick() },
        contentAlignment = Alignment.Center,
    ) {
        // 各档位共用固定内容槽，角标、说明长度和观看进度不改变金额的位置。
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(26.dp))
            Box(
                modifier = Modifier.fillMaxWidth().height(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                com.kineticafeel.shortdrama.ui.components.FittedAmountText(
                    text = if (tier.isSpecial) {
                        currency.formatTierAmount(tier.prices, tier.amount)
                    } else {
                        currency.formatAbbreviatedTierAmount(tier.prices, tier.amount)
                    },
                    color = if (exhausted) TextSecondary else if (withdrawable) Color(0xFF7059FA) else if (lockedStyle) WithdrawGold else Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
            Box(
                modifier = Modifier.fillMaxWidth().height(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                com.kineticafeel.shortdrama.ui.components.FittedAmountText(
                    text = subtitle,
                    color = if (withdrawable) Color(0xFF7059FA) else TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center,
                )
            }
            if (showWatchRequirement) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    TierWatchProgressBar(progress = watchProgress)
                }
            }
        }
        // 「Day N Unlock」角标：贴卡片右上角，左下 + 右上圆角（与卡片外圈同色），设计稿 1365-717。
        if (showUnlockBadge || withdrawable) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(topEnd = 12.dp, bottomStart = 12.dp))
                    .background(if (withdrawable) WithdrawGold else LockedRing)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = if (withdrawable) stringResource(R.string.withdraw_withdrawable)
                        else stringResource(R.string.withdraw_unlock_day, tier.threshold.unlockCheckIn),
                    color = LockedBadgeText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun tierWatchProgress(tier: WithdrawTier, watchedEpisodes: Int, watchWaived: Boolean): Float {
    val target = tier.threshold.watch
    if (target <= 0) return 1f
    if (watchWaived || watchedEpisodes >= target) return 1f
    return watchedEpisodes.coerceAtLeast(0).toFloat() / target.toFloat()
}

/** 有观看门槛的任意档位都复用同一套 UI；抽奖豁免时门槛为 0，但仍保留满进度与豁免提示。 */
private fun hasWatchRequirement(tier: WithdrawTier, watchWaived: Boolean): Boolean =
    tier.threshold.watch > 0 || watchWaived

internal fun canContinueWatching(tier: WithdrawTier, watchWaived: Boolean, exhausted: Boolean): Boolean =
    tier.isSpecial && tier.threshold.watch > 0 && !watchWaived && !exhausted

/* ----- 档位观看进度条：未满＝流动光影；满档＝叠加雷电（游戏「充能完成」即视感） ----- */

/** 充能脉冲一周期 2π。 */
private val TierPulseTau = (2.0 * PI).toFloat()

/** GLSL 风格哈希：把整数种子散列到 [0,1)，让每次闪电生成不同的锯齿形状。 */
private fun boltHash(seed: Int): Float {
    val x = sin(seed * 12.9898f) * 43758.5469f
    return x - floor(x)
}

@Composable
private fun TierWatchProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val p = progress.coerceIn(0f, 1f)
    val full = p >= 1f
    val fx = rememberInfiniteTransition(label = "tierProgressFx")
    // 流动掠光：沿已填充段缓缓从左到右循环掠过（放慢、压暗，避免抢视觉焦点）。
    val flow by fx.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "tierFlow",
    )
    // 雷电相位：满档时缓慢循环，驱动锯齿换形与频闪（节奏放慢、平滑淡入淡出）。
    val bolt by fx.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "tierBolt",
    )
    // 充能脉冲：满档时整条进度做轻微的明暗呼吸。
    val pulse by fx.animateFloat(
        initialValue = 0f,
        targetValue = TierPulseTau,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "tierPulse",
    )

    Canvas(modifier = modifier.width(70.dp).height(14.dp)) {
        val trackHeight = 3.dp.toPx()
        val centerY = size.height / 2f
        val top = centerY - trackHeight / 2f
        val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

        drawRoundRect(
            color = TierProgressTrack,
            topLeft = Offset(0f, top),
            size = Size(size.width, trackHeight),
            cornerRadius = corner,
        )
        if (p <= 0f) return@Canvas

        val progressWidth = (size.width * p).coerceIn(0f, size.width)
        val fillPath = Path().apply {
            addRoundRect(
                RoundRect(
                    left = 0f,
                    top = top,
                    right = progressWidth,
                    bottom = top + trackHeight,
                    cornerRadius = corner,
                )
            )
        }

        // 已填充段：品牌粉→橙 + 裁剪在内的流动掠光（满档再叠一层充能高光）。
        clipPath(fillPath) {
            drawRect(
                brush = Brush.horizontalGradient(listOf(WithdrawAccent, WithdrawAccent), startX = 0f, endX = progressWidth),
                topLeft = Offset(0f, top),
                size = Size(progressWidth, trackHeight),
            )
            if (full) {
                val charge = 0.12f + 0.12f * sin(pulse).coerceAtLeast(0f)
                drawRect(
                    color = TierFlowLight.copy(alpha = charge),
                    topLeft = Offset(0f, top),
                    size = Size(progressWidth, trackHeight),
                )
            }
            val bandWidth = (progressWidth * 0.5f).coerceAtLeast(trackHeight * 4f)
            val bandX = -bandWidth + (progressWidth + bandWidth) * flow
            drawRect(
                brush = Brush.horizontalGradient(
                    0.00f to Color.Transparent,
                    0.50f to TierFlowLight.copy(alpha = 0.45f),
                    1.00f to Color.Transparent,
                    startX = bandX,
                    endX = bandX + bandWidth,
                ),
                topLeft = Offset(0f, top),
                size = Size(progressWidth, trackHeight),
            )
        }

        // 满档雷电：在已填充段周围迸发电光锯齿（不裁剪 → 允许溢出轨道，像围着进度条放电）。
        if (full) drawTierLightning(bolt, progressWidth, centerY, trackHeight)
    }
}

/** 满档电光：两道异相频闪的锯齿电弧，白芯 + 电光蓝外发光，逐闪换形。 */
private fun DrawScope.drawTierLightning(
    phase: Float,
    progressWidth: Float,
    centerY: Float,
    trackHeight: Float,
) {
    val left = trackHeight
    val right = progressWidth - trackHeight
    if (right - left < trackHeight * 4f) return

    val boltCount = 2
    val segs = 7
    val amp = trackHeight * 1.1f
    val flashesPerCycle = 2

    repeat(boltCount) { b ->
        val local = (phase + b * 0.5f) % 1f
        val slot = (local * flashesPerCycle).toInt()
        val frac = local * flashesPerCycle - slot
        val on = 0.45f
        if (frac > on) return@repeat
        val a = sin(PI * (frac / on)).toFloat()   // 平滑淡入淡出，不再频闪式硬切
        val seed = b * 131 + slot * 53

        val path = Path()
        for (k in 0..segs) {
            val tt = k / segs.toFloat()
            val x = left + (right - left) * tt
            val edge = if (k == 0 || k == segs) 0.15f else 1f
            val y = centerY + (boltHash(seed + k) - 0.5f) * 2f * amp * edge
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = TierBoltGlow.copy(alpha = 0.38f * a),
            style = Stroke(width = trackHeight * 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = path,
            color = TierBoltCore.copy(alpha = 0.8f * a),
            style = Stroke(width = trackHeight * 0.55f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/* ----------------------------- Live Event / 观看门槛说明 ----------------------------- */

@Composable
private fun WatchThresholdNoticeCard(
    tier: WithdrawTier,
    watchedEpisodes: Int,
    watchWaived: Boolean,
    showRewardHint: Boolean,
    onContinueWatching: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val watchTarget = tier.threshold.watch
    if (watchTarget <= 0 && !watchWaived) return
    val remainingEpisodes = (watchTarget - watchedEpisodes).coerceAtLeast(0)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardSurface)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.withdraw_event_cash),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                contentScale = ContentScale.Fit,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (watchWaived) {
                        stringResource(R.string.withdraw_watch_waived_notice_title)
                    } else {
                        stringResource(R.string.withdraw_special_notice_title, watchTarget)
                    },
                    color = WithdrawGold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        watchWaived -> stringResource(R.string.withdraw_watch_waived_notice_body)
                        remainingEpisodes == 0 -> stringResource(R.string.withdraw_watch_requirement_met)
                        else -> stringResource(R.string.withdraw_special_notice_body, remainingEpisodes)
                    },
                    color = LiveEventBody,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (tier.isSpecial && !watchWaived && showRewardHint) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_withdraw_notice_info),
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.padding(top = 2.dp).size(10.dp),
                        )
                        Text(
                            text = stringResource(R.string.withdraw_special_notice_reward_hint),
                            color = TextSecondary,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                        )
                    }
                }
            }
        }
        if (onContinueWatching != null) {
            ContinueWatchingNoticeButton(onClick = onContinueWatching)
        }
    }
}

@Composable
private fun ContinueWatchingNoticeButton(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(ContinueWatchingBg)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_withdraw_continue_play),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            colorFilter = ColorFilter.tint(ContinueWatchingAccent),
        )
        Text(
            text = stringResource(R.string.withdraw_success_continue_watching),
            color = ContinueWatchingAccent,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f, fill = false)
                .shimmerLoop(durationMillis = 1400, intervalMillis = 1000, highlightAlpha = 0.32f),
        )
    }
}

/* ----------------------------- 支付方式 ----------------------------- */

@Composable
private fun PaymentMethodBlock(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val paymentMethod = AppMarket.current().paymentMethod
    val store = remember { PaymentAccountStore.get(context) }
    // 选中态由「当前地区对应的收款方式是否已绑定」驱动：各地区收款账号互不串用。
    val boundAccount by store.account.collectAsState()
    val account = boundAccount?.takeIf { it.matchesMarket(AppMarket.current()) }
    var showDialog by remember { mutableStateOf(false) }
    var targetOrg by remember { mutableStateOf(IndonesiaTargetOrg.DANA) }
    val comingSoonText = stringResource(R.string.withdraw_pay_coming_soon)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.withdraw_payment_method),
            color = PaymentLabel,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            if (paymentMethod == WithdrawPaymentMethod.INDONESIA_WALLET) {
                IndonesiaTargetOrg.entries.forEach { wallet ->
                    PaymentPill(
                        text = wallet.displayName,
                        selected = account?.targetOrg == wallet,
                        modifier = Modifier.weight(1f),
                        onClick = { targetOrg = wallet; showDialog = true },
                    )
                }
            } else if (paymentMethod == WithdrawPaymentMethod.PIX) {
                PaymentPill(
                    text = stringResource(R.string.withdraw_pay_pix),
                    selected = account != null,
                    // 点 Pix：未绑定→新增；已绑定→编辑。两种情况都开同一个弹框（带回填）。
                    modifier = Modifier.weight(1f),
                    onClick = { showDialog = true },
                )
                PaymentPill(
                    text = stringResource(R.string.withdraw_pay_pagbank),
                    selected = false,
                    // PagBank 暂未开放，点击只提示即将到来。
                    modifier = Modifier.weight(1f),
                    onClick = {
                        Toast.makeText(context, comingSoonText, Toast.LENGTH_SHORT).show()
                    },
                )
            } else {
                PaymentPill(
                    text = if (!AppMarket.current().supportsSpecialWithdraw) AppMarket.current().localWithdrawalProfile().channel
                    else stringResource(R.string.withdraw_pay_email),
                    selected = account != null,
                    modifier = Modifier.weight(1f),
                    onClick = { showDialog = true },
                )
            }
        }
        if (paymentMethod == WithdrawPaymentMethod.PIX && account != null && !account.hasRequiredPayoutDetails) {
            Text(stringResource(R.string.pix_complete_details), color = BadgePink, fontSize = 12.sp)
        }
    }

    if (showDialog) {
        LinkPixAccountDialog(
            paymentMethod = paymentMethod,
            initial = account?.takeIf { paymentMethod != WithdrawPaymentMethod.INDONESIA_WALLET || it.targetOrg == targetOrg },
            targetOrg = targetOrg,
            onConfirm = {
                ReelPerksAnalytics.paymentAccountBind(
                    account = it,
                    isEdit = account != null,
                )
                store.bind(it)
                showDialog = false
            },
            onDismiss = { showDialog = false },
        )
    }
}

@Composable
private fun PaymentPill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) PixSelectedBg else CardSurface)
            .then(
                if (selected) Modifier.border(1.dp, SelectedCardBorder, RoundedCornerShape(12.dp)) else Modifier
            )
            .noRippleClickable(onClick = onClick)
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/* ----------------------------- 底部按钮 ----------------------------- */

@Composable
private fun WithdrawNowButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 未达可点条件（未选档 / 未绑定收款方式）默认置灰，且不可点击。
    val background = if (enabled) {
        Brush.horizontalGradient(listOf(Color(0xFF7059FA), Color(0xFF7059FA)))
    } else {
        Brush.horizontalGradient(listOf(DisabledButton, DisabledButton))
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 30.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .then(if (enabled) Modifier.noRippleClickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.withdraw_now),
            color = if (enabled) Color.White else DisabledButtonText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            softWrap = false,
        )
    }
}

/* ----------------------------- 社会证明（Payment Proofs） ----------------------------- */

private val ProofGreen = Color(0xFF1AA251)         // "Pix enviado" 状态绿
private val ReceiptTitleGray = Color(0xFF333333)   // 回执金额（深灰）
private val ReceiptLabelGray = Color(0xFF999999)   // 回执左侧字段名
private val ReceiptValueGray = Color(0xFF666666)   // 回执右侧字段值
private val ProofQuoteGray = Color(0xFFEAEAEA)     // 用户评价文字
private val ReceiptDivider = Color(0xFFE5E5E5)     // 回执分隔线

/**
 * 「Payment Proofs」社会证明区块（设计稿 1365-969）：标题 + 若干到账凭证卡。
 * 内容来自静态本地配置 [WithdrawProofsConfigLoader]，纯展示、不可交互。
 */
@Composable
private fun PaymentProofsBlock(
    proofs: List<WithdrawProof>,
    labels: WithdrawProofReceiptLabels,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.withdraw_proofs_title),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
        proofs.forEach { proof -> ProofCard(proof, labels) }
    }
}

@Composable
private fun ProofCard(proof: WithdrawProof, labels: WithdrawProofReceiptLabels) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardSurface)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 头部：头像 + 用户名 + 星级 + 评价
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProofAvatar(
                name = proof.name,
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = proof.name,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (proof.rating > 0) {
                        ProofStars(proof.rating)
                    }
                }
                if (proof.quote.isNotBlank()) {
                    Text(text = proof.quote, color = ProofQuoteGray, fontSize = 11.sp)
                }
            }
        }
        // 白色到账回执卡
        ProofReceipt(proof, labels)
    }
}

@Composable
private fun ProofStars(rating: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(rating.coerceIn(0, 5)) {
            Icon(
                painter = painterResource(R.drawable.ic_star),
                contentDescription = null,
                tint = WithdrawGold,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

@Composable
private fun ProofAvatar(name: String) {
    // Reuse the two avatar illustrations supplied by the receipt design.
    val avatarRes = if (name.hashCode() and 1 == 0) {
        R.drawable.withdraw_avatar_two
    } else {
        R.drawable.withdraw_avatar_one
    }
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape),
    ) {
        Image(
            painter = painterResource(avatarRes),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun ProofReceipt(proof: WithdrawProof, labels: WithdrawProofReceiptLabels) {
    val amountText = proof.amountText.ifBlank { LocalCurrencyController.current.format(proof.amount) }
    val recipient = proof.account.ifBlank { proof.name }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 到账状态 + 金额
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(ProofGreen),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = labels.status,
                color = ProofGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Text(
            text = amountText,
            color = ReceiptTitleGray,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        // 回执字段：金额 / 收款对象 / 机构 / 时间
        ProofReceiptRow(stringResource(R.string.withdraw_proof_amount), amountText)
        ProofReceiptRow(labels.recipient, recipient)
        if (proof.method.isNotBlank()) {
            ProofReceiptRow(labels.method, proof.method)
        }
        if (proof.date.isNotBlank()) {
            ProofReceiptRow(labels.date, proof.date)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ReceiptDivider),
        )
        if (proof.txnId.isNotBlank()) {
            Text(
                text = labeledValue(labels.txn, proof.txnId),
                color = TextSecondary,
                fontSize = 12.sp,
            )
        }
    }
}

private fun labeledValue(label: String, value: String): String =
    when {
        label.isBlank() -> value
        label.endsWith(":") -> "$label $value"
        else -> "$label: $value"
    }

@Composable
private fun ProofReceiptRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = ReceiptLabelGray, fontSize = 14.sp)
        Text(text = value, color = ReceiptValueGray, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}
