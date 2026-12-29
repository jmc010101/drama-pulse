package com.kineticafeel.shortdrama.ui.screens.tasks

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.LocalMoneyEnabled
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.CashPoolRepository
import com.kineticafeel.shortdrama.data.economy.CashPoolStatus
import com.kineticafeel.shortdrama.data.economy.CashPoolTask
import com.kineticafeel.shortdrama.data.economy.CashPoolTaskStatus
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.RewardCoinIcon
import com.kineticafeel.shortdrama.ui.components.formatActivityCash
import com.kineticafeel.shortdrama.ui.components.formatWalletCash
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.CoinGold
import com.kineticafeel.shortdrama.ui.theme.RewardSurface
import com.kineticafeel.shortdrama.ui.theme.SheetRowBg
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetSecondary
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger

private val PoolGold = Brush.verticalGradient(
    0f to Color(0xFFFFE39B), 0.55f to CoinGold, 1f to Color(0xFFFF9D24),
)
private val MultiplierBrush = Brush.horizontalGradient(listOf(Color(0xFFFFA54F), Color(0xFFFF5138)))
private val PoolPanelBrush = Brush.linearGradient(listOf(Color(0xFF42211B), Color(0xFF21181B)))
private val TaskBrush = Brush.linearGradient(listOf(Color(0xFF2B2021), Color(0xFF211B1E)))
private val ClaimBrush = Brush.horizontalGradient(listOf(Color(0xFFFF8627), Color(0xFFF73238)))
private val JoinBrush = SolidColor(Color(0xFFF62D3A))
private val PoolPanelShape = RoundedCornerShape(18.dp)
private val TaskShape = RoundedCornerShape(14.dp)
private const val MILLIS_PER_SECOND = 1_000L
private const val MILLIS_PER_MINUTE = 60_000L
private const val SECONDS_PER_HOUR = 3_600L
private const val SECONDS_PER_DAY = 24 * SECONDS_PER_HOUR

internal data class CashPoolCountdown(val days: Int, val time: String)

internal fun cashPoolCountdown(remainingMillis: Long, locale: Locale): CashPoolCountdown {
    val seconds = if (remainingMillis > 0) (remainingMillis - 1) / MILLIS_PER_SECOND + 1 else 0L
    val days = if (seconds > SECONDS_PER_DAY) seconds / SECONDS_PER_DAY else 0L
    val hours = (seconds - days * SECONDS_PER_DAY) / SECONDS_PER_HOUR
    val time = String.format(locale, "%02d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60)
    return CashPoolCountdown(days.toInt(), time)
}

@Composable
internal fun CashPoolScreen(
    onBack: () -> Unit,
    onContinueWatching: () -> Unit,
    onClaimTask: (CashPoolTask) -> Unit,
    onClaimPrize: (String) -> Unit,
    deferPeriodRefresh: Boolean = false,
) {
    val context = LocalContext.current
    val currency = LocalCurrencyController.current
    val market = currency.market
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val config by CoinEconomyConfigManager.config.collectAsState()
    val available = LocalMoneyEnabled.current && config?.cashPool?.poolAmount(market.key) != null
    val repository = remember(context) { CashPoolRepository.get(context) }
    var status by remember(market.key) { mutableStateOf<CashPoolStatus?>(null) }
    var joining by remember(market.key) { mutableStateOf(false) }
    var joinDialog by remember(market.key) { mutableStateOf<CashPoolStatus?>(null) }
    val currentMarket by rememberUpdatedState(market.key)
    val scope = rememberCoroutineScope()
    // 每次进入都从顶部开始，滚动状态仅在本次页面组合内生效。
    val scroll = remember { ScrollState(initial = 0) }
    var tasksOffset by remember { mutableStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var reported by remember(market.key) { mutableStateOf(false) }
    val locale = Locale.forLanguageTag(currency.language.tag)
    LaunchedEffect(available, lifecycle, market.key) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                reported = false
            }
        }
    }
    LaunchedEffect(repository, market.key, available, lifecycle, deferPeriodRefresh, joining) {
        if (!available) {
            status = null
            joinDialog = null
            return@LaunchedEffect
        }
        // 从按下 Claim 到到账弹窗关闭，保留刚结算的期次。
        if (deferPeriodRefresh || joining) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                now = System.currentTimeMillis()
                val loaded = repository.status(market)
                if (joining) break
                status = loaded
                if (loaded != null && !reported) {
                    ReelPerksAnalytics.walletEvent("page_show", mapOf("page_name" to "cash_prize_pool",
                        "activity_period_id" to loaded.periodId, "activity_state" to loaded.state))
                    reported = true
                }
                delay(MILLIS_PER_SECOND)
            }
        }
    }
    CashPoolContent(
        visible = status?.takeIf { available },
        market = market,
        locale = locale,
        now = now,
        scroll = scroll,
        onTasksPositioned = { tasksOffset = it },
        onBack = onBack,
        onClaimTask = onClaimTask,
        actionEnabled = !deferPeriodRefresh && !joining && joinDialog == null,
        onAction = { visible ->
            // 弹窗窗口生效前，底部操作已经切换到继续观看。也要挡住这时的连点。
            if (joining || joinDialog != null) return@CashPoolContent
            when {
                visible.finalPrize != null -> onClaimPrize(visible.periodId)
                visible.canJoin -> {
                    joining = true
                    scope.launch {
                        try {
                            val joined = repository.join(market, visible.periodId)
                            if (market.key == currentMarket) {
                                status = joined ?: repository.status(market)
                                if (joined != null) joinDialog = joined
                                else Toast.makeText(context, R.string.reward_activity_unavailable, Toast.LENGTH_SHORT).show()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            CoreLogger.w("CashPool: join failed period=${visible.periodId} market=${market.key}", error)
                            if (market.key == currentMarket) {
                                Toast.makeText(context, R.string.reward_claim_error, Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            joining = false
                        }
                    }
                }
                else -> onContinueWatching()
            }
        },
    )
    joinDialog?.takeIf { available }?.let { joined ->
        CashPoolJoinDialog(
            poolAmount = formatActivityCash(joined.poolAmount, market, 10_000),
            expectedPrize = formatWalletCash(joined.expectedPrize, market),
            onDismiss = { joinDialog = null },
            onViewTasks = {
                joinDialog = null
                scope.launch { scroll.animateScrollTo(tasksOffset) }
            },
        )
    }
}

@Composable
private fun CashPoolContent(
    visible: CashPoolStatus?,
    market: AppMarket,
    locale: Locale,
    now: Long,
    scroll: ScrollState,
    onTasksPositioned: (Int) -> Unit,
    onBack: () -> Unit,
    onClaimTask: (CashPoolTask) -> Unit,
    actionEnabled: Boolean,
    onAction: (CashPoolStatus) -> Unit,
) {
    val formatter = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    BoxWithConstraints(Modifier.fillMaxSize().background(BackgroundBlack).statusBarsPadding().navigationBarsPadding()) {
        // 三键导航或较短的屏幕优先收紧留白，正文过长时仍可滚动。
        val compact = maxHeight < 818.dp
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 55.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp)) {
                    Icon(
                        painterResource(R.drawable.detail_back),
                        stringResource(R.string.cd_back),
                        tint = TextPrimary,
                        modifier = Modifier.size(36.dp)
                            .background(Color(0x6E180A0D), CircleShape)
                            .border(0.85.dp, Color(0x30FFE3D8), CircleShape)
                            .padding(5.dp),
                    )
                }
                Text(
                    stringResource(R.string.cash_pool_title),
                    color = TextPrimary, fontSize = 19.sp, lineHeight = 23.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 60.dp),
                )
            }
            if (visible == null) return@Column

            val finalPrize = visible.finalPrize
            val settled = finalPrize != null
            val canJoin = visible.canJoin
            val multiplierFormatter = remember(locale) {
                NumberFormat.getNumberInstance(locale).apply {
                    minimumFractionDigits = 2
                    maximumFractionDigits = 4
                }
            }
            Column(
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(start = 16.dp, top = if (compact) 8.dp else 11.dp, end = 16.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val countdown = cashPoolCountdown(visible.endsAtMillis - now, locale)
                val duration = if (countdown.days > 0) {
                    pluralStringResource(
                        R.plurals.cash_pool_countdown_days,
                        countdown.days,
                        formatter.format(countdown.days),
                        countdown.time,
                    )
                } else {
                    countdown.time
                }
                CashPoolHero(
                    amount = formatActivityCash(visible.poolAmount, market, 10_000),
                    participants = formatter.format(visible.participants),
                    duration = duration,
                )

                Spacer(Modifier.height(15.dp))
                when {
                    finalPrize != null -> CashPoolSettlement(formatWalletCash(finalPrize, market))
                    !visible.joined -> CashPoolEligibility(visible, formatter)
                    else -> CashPoolEstimate(
                        multiplier = "×${multiplierFormatter.format(visible.multiplier)}",
                        amount = formatActivityCash(visible.expectedPrize, market, 10_000),
                    )
                }

                Text(
                    stringResource(R.string.cash_pool_tasks),
                    color = TextPrimary, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Start)
                        .onPlaced { onTasksPositioned(it.positionInParent().y.roundToInt()) }
                        .padding(start = 2.dp, top = if (compact) 12.dp else 16.dp, bottom = if (compact) 8.dp else 10.dp),
                )
                CashPoolTaskPanel(
                    status = visible,
                    compact = compact,
                    formatter = formatter,
                    multiplierFormatter = multiplierFormatter,
                    onClaimTask = onClaimTask,
                )
            }
            Row(
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (compact) 12.dp else 24.dp)
                    .fillMaxWidth().heightIn(min = 46.dp)
                    .shadow(6.dp, CircleShape, ambientColor = Color(0xFFCA2E11), spotColor = Color(0xFFCA2E11))
                    .background(if (canJoin) JoinBrush else SunsetAction)
                    .border(0.8.dp, Color(0x42FFD5A4), CircleShape)
                    .clickable(enabled = actionEnabled, role = Role.Button) { onAction(visible) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (visible.joined && !settled) {
                    Image(painterResource(R.drawable.sunset_play), null, Modifier.size(20.dp).padding(2.dp))
                }
                Text(
                    stringResource(when {
                        settled -> R.string.cash_pool_claim_cash
                        canJoin -> R.string.cash_pool_join_now
                        else -> R.string.withdraw_success_continue_watching
                    }),
                    color = TextPrimary, fontSize = 15.sp, lineHeight = 18.5.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun CashPoolHero(amount: String, participants: String, duration: String) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().background(RewardSurface, shape)
            .border(0.8.dp, Color(0xF2493D40), shape),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 120.dp).padding(start = 18.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                Text(
                    stringResource(R.string.cash_pool_title),
                    color = TextPrimary, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(7.dp))
                FittedAmountText(amount, CoinGold, 36.sp, FontWeight.ExtraBold, brush = PoolGold)
                Text(
                    stringResource(R.string.cash_pool_participants, participants),
                    color = TextSecondary, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                )
            }
            Image(painterResource(R.drawable.sunset_trophy), null, Modifier.size(113.dp))
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color(0x99513735))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 50.dp)
                .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.cash_pool_countdown),
                color = TextSecondary, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                duration, color = TextPrimary, fontSize = 19.sp, lineHeight = 23.sp,
                fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.End,
                modifier = Modifier.weight(1.35f),
            )
        }
    }
}

private fun poolPanel() = Modifier.fillMaxWidth()
    .background(PoolPanelBrush, PoolPanelShape)
    .border(1.dp, Color(0x85FFC386), PoolPanelShape)

@Composable
private fun CashPoolEligibility(status: CashPoolStatus, formatter: NumberFormat) {
    val goal = status.qualifyingEpisodes
    val completed = minOf(status.qualifiedEpisodes, goal)
    val remaining = goal - completed
    Column(poolPanel().heightIn(min = 145.dp).padding(top = 14.dp, bottom = 16.dp)) {
        Row(Modifier.padding(start = 14.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(
                painterResource(if (status.canJoin) R.drawable.withdraw_success else R.drawable.sunset_lock),
                null, Modifier.padding(top = 2.dp).size(56.dp, 60.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.cash_pool_unlock),
                    color = TextPrimary, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    if (status.canJoin) stringResource(R.string.cash_pool_ready_to_join)
                    else pluralStringResource(R.plurals.cash_pool_more_episodes, remaining, formatter.format(remaining)),
                    color = TextSecondary, fontSize = 13.sp, lineHeight = 16.sp,
                )
            }
        }
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp)) {
            PoolProgress(completed.toLong(), goal.toLong(), 12.dp, SheetRowBg)
            Text(
                stringResource(R.string.cash_pool_episodes, formatter.format(completed), formatter.format(goal)),
                color = if (status.canJoin) Color(0xFFFF9056) else TextSecondary,
                fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 7.dp),
            )
        }
    }
}

@Composable
private fun CashPoolEstimate(multiplier: String, amount: String) {
    Row(
        poolPanel().heightIn(min = 94.dp).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PoolValueLabel(stringResource(R.string.cash_pool_multiplier))
            FittedAmountText(
                multiplier, CoinGold, 28.sp, FontWeight.ExtraBold,
                textAlign = TextAlign.Center, fillWidth = false, brush = MultiplierBrush,
            )
        }
        Box(Modifier.width(1.dp).height(72.dp).background(Color(0x1FFFFFFF)))
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PoolValueLabel(stringResource(R.string.cash_pool_estimate))
            FittedAmountText(
                amount, CoinGold, 30.sp, FontWeight.ExtraBold, textAlign = TextAlign.Center, brush = PoolGold,
            )
        }
    }
}

@Composable
private fun PoolValueLabel(label: String) {
    Text(
        label, color = TextSecondary, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun CashPoolSettlement(amount: String) {
    Column(
        poolPanel().heightIn(min = 123.dp).padding(horizontal = 12.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            stringResource(R.string.cash_pool_settlement),
            color = TextSecondary, fontSize = 15.sp, lineHeight = 18.5.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Image(painterResource(R.drawable.reward_wallet_cash), null, Modifier.size(66.dp, 64.dp))
            FittedAmountText(amount, CoinGold, 32.sp, FontWeight.ExtraBold, fillWidth = false, brush = PoolGold)
        }
    }
}

@Composable
private fun CashPoolTaskPanel(
    status: CashPoolStatus,
    compact: Boolean,
    formatter: NumberFormat,
    multiplierFormatter: NumberFormat,
    onClaimTask: (CashPoolTask) -> Unit,
) {
    val settled = status.finalPrize != null
    val blocked = settled || !status.joined
    // 锁定和结算态用三行任务作遮罩背景。参与期间只隐藏已领取的当日签到任务。
    val rows = if (blocked) status.tasks.take(3) else status.tasks.filterNot { it.hideCheckIn }
    if (rows.isEmpty() && !blocked) return
    val rowHeight = when {
        !compact || !blocked -> 85.dp
        settled -> 75.dp
        else -> 68.dp
    }

    Box(Modifier.fillMaxWidth()) {
        Column(
            modifier = if (blocked) Modifier.blur(3.dp).clearAndSetSemantics {} else Modifier,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            rows.forEach { task ->
                CashPoolTaskRow(task, formatter, multiplierFormatter, status.joined, settled, rowHeight) {
                    onClaimTask(task.task)
                }
            }
        }
        if (blocked) {
            Box(Modifier.matchParentSize().background(RewardSurface.copy(alpha = 0.5f), RoundedCornerShape(12.dp)))
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp)
                    .align(Alignment.Center).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painterResource(if (settled) R.drawable.withdraw_success else R.drawable.sunset_lock),
                    contentDescription = null,
                    modifier = Modifier.size(56.dp, 60.dp),
                )
                Text(
                    stringResource(when {
                        settled -> R.string.cash_pool_ended
                        status.canJoin -> R.string.cash_pool_tasks_locked_until_join
                        else -> R.string.cash_pool_locked
                    }),
                    color = Color.White, fontSize = 15.sp, lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CashPoolTaskRow(
    task: CashPoolTaskStatus,
    formatter: NumberFormat,
    multiplierFormatter: NumberFormat,
    joined: Boolean,
    settled: Boolean,
    rowHeight: Dp,
    onClaim: () -> Unit,
) {
    val inMinutes = task.task == CashPoolTask.WATCH_TIME && task.goal % MILLIS_PER_MINUTE == 0L
    val unit = when {
        inMinutes -> MILLIS_PER_MINUTE
        task.task == CashPoolTask.WATCH_TIME -> MILLIS_PER_SECOND
        else -> 1L
    }
    val goalText = formatter.format(task.goal / unit)
    val label = when (task.task) {
        CashPoolTask.WATCH_TIME -> stringResource(
            if (inMinutes) R.string.cash_pool_task_watch_minutes else R.string.cash_pool_task_watch_seconds,
            goalText,
        )
        CashPoolTask.WATCH_EPISODES -> stringResource(R.string.cash_pool_task_watch_episodes, goalText)
        CashPoolTask.FULL_DRAMA -> pluralStringResource(
            R.plurals.cash_pool_task_dramas,
            task.goal.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            goalText,
        )
        CashPoolTask.CHECK_IN -> stringResource(R.string.cash_pool_task_check_in)
        CashPoolTask.RING -> stringResource(R.string.cash_pool_task_ring, goalText)
        CashPoolTask.BOX -> stringResource(R.string.cash_pool_task_box, goalText)
    }
    val icon = when (task.task) {
        CashPoolTask.WATCH_TIME, CashPoolTask.CHECK_IN -> R.drawable.tasks_checkin_calendar
        CashPoolTask.WATCH_EPISODES -> R.drawable.sunset_rocket
        CashPoolTask.FULL_DRAMA -> R.drawable.tasks_watch
        CashPoolTask.RING -> R.drawable.sunset_coin
        CashPoolTask.BOX -> R.drawable.reward_coin_chest
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = rowHeight)
            .background(TaskBrush, TaskShape).border(0.86.dp, Color(0xB3664842), TaskShape)
            .padding(start = 10.dp, end = 15.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(icon), null, Modifier.padding(bottom = 9.dp).size(43.dp))
        Column(Modifier.weight(1f).padding(start = 9.dp, end = 24.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    label, color = TextPrimary, fontSize = 15.sp, lineHeight = 18.5.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                if (joined) {
                    val current = formatter.format(task.progress / unit)
                    val progress = when {
                        inMinutes -> stringResource(R.string.cash_pool_progress_minutes, current, goalText)
                        task.task == CashPoolTask.WATCH_TIME -> stringResource(R.string.cash_pool_progress_seconds, current, goalText)
                        else -> "$current/$goalText"
                    }
                    Text(
                        progress, color = TextSecondary, fontSize = 11.sp, lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
            if (joined) {
                Spacer(Modifier.height(8.dp))
                PoolProgress(task.progress, task.goal, 6.dp, Color(0x33FFFFFF))
                Spacer(Modifier.height(11.dp))
            } else {
                Spacer(Modifier.height(10.dp))
            }
            FlowRow {
                Row(Modifier.widthIn(min = 77.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.reward_wallet_cash), null, Modifier.size(17.dp))
                    Text(
                        "+" + multiplierFormatter.format(task.multiplier),
                        color = TextPrimary, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 3.dp),
                    )
                }
                task.baseCoins?.let { coins ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RewardCoinIcon(Modifier.size(18.dp))
                        Text(
                            "+" + formatter.format(coins),
                            color = Color(0xFFFFCA5A), fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 5.dp),
                        )
                    }
                }
            }
        }
        val claimable = joined && !settled && task.claimable
        TaskClaimButton(
            claimable = claimable,
            finished = settled || (joined && !claimable && task.progress >= task.goal),
            onClaim = onClaim,
        )
    }
}

@Composable
private fun TaskClaimButton(claimable: Boolean, finished: Boolean, onClaim: () -> Unit) {
    val style = when {
        finished -> Modifier.background(Color(0xFF77351E)).border(0.75.dp, Color(0x73E97838), CircleShape)
        claimable -> Modifier.background(ClaimBrush)
        else -> Modifier.background(SunsetSecondary).border(0.9.dp, Color(0xA68B5846), CircleShape)
    }
    Box(
        Modifier.widthIn(min = if (finished) 78.dp else 76.dp, max = 106.dp)
            .heightIn(min = if (finished) 31.dp else 34.dp)
            .clip(CircleShape).then(style)
            .clickable(enabled = claimable, role = Role.Button, onClick = onClaim)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(if (finished) R.string.cash_pool_finished else R.string.tasks_claim),
            color = if (finished) Color(0xFFAE6540) else TextPrimary,
            fontSize = if (finished) 12.sp else 15.sp,
            lineHeight = if (finished) 15.sp else 18.5.sp,
            fontWeight = if (finished) FontWeight.SemiBold else FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PoolProgress(value: Long, goal: Long, height: Dp, trackColor: Color) {
    val fraction = if (goal > 0) (value.toFloat() / goal).coerceIn(0f, 1f) else 0f
    Box(
        Modifier.fillMaxWidth().height(height).progressSemantics(fraction)
            .background(trackColor, CircleShape),
    ) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(SunsetAction, CircleShape))
    }
}
