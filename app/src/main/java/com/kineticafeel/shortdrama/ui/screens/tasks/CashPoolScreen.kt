package com.kineticafeel.shortdrama.ui.screens.tasks

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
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
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger

private val PoolGold = Color(0xFFFFD34D)
private val PoolPurple = Color(0xFF6547F7)
private val PoolSurface = Color(0xFF060606)
private val TaskPanel = Color(0xFF211B31)
private val DimText = Color(0xFFCBC3D6)
private val PanelShape = RoundedCornerShape(12.dp)
private val PoolActionGradient = Brush.verticalGradient(listOf(Color(0xFF8B49FB), Color(0xFF6333F5)))
private val PoolJoinGradient = Brush.verticalGradient(0.14f to Color(0xFFF6BB4D), 1f to Color(0xFFF16603))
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
    val formatter = remember(locale) { NumberFormat.getIntegerInstance(locale) }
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
    val visible = status?.takeIf { available }

    Box(Modifier.fillMaxSize().background(PoolSurface)) {
        Box(
            Modifier.fillMaxWidth().height(500.dp)
                .background(Brush.horizontalGradient(listOf(Color(0xFF221548), Color(0xFF291D6E), Color(0xFF442869))))
                .background(Brush.verticalGradient(listOf(PoolSurface.copy(alpha = 0f), PoolSurface))),
        )
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        stringResource(R.string.cd_back),
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Text(
                    stringResource(R.string.cash_pool_title),
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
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
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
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

                Spacer(Modifier.height(if (visible.joined) 26.dp else 4.dp))
                when {
                    finalPrize != null -> {
                        Column(
                            poolPanel().heightIn(min = 122.dp).padding(horizontal = 12.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                        ) {
                            Text(
                                stringResource(R.string.cash_pool_settlement),
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                            PrizeAmount(formatWalletCash(finalPrize, market), 30, 62.dp)
                        }
                    }
                    !visible.joined -> CashPoolEligibility(visible, formatter)
                    else -> {
                        Row(
                            poolPanel().heightIn(min = 80.dp).padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                PoolValueLabel(stringResource(R.string.cash_pool_multiplier))
                                FittedAmountText(
                                    "×${multiplierFormatter.format(visible.multiplier)}",
                                    PoolGold, 22.sp, FontWeight.Bold, textAlign = TextAlign.Center,
                                )
                            }
                            Box(Modifier.width(1.dp).height(64.dp).background(Color.White.copy(alpha = .10f)))
                            Column(Modifier.weight(1f).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                PoolValueLabel(stringResource(R.string.cash_pool_estimate))
                                PrizeAmount(formatActivityCash(visible.expectedPrize, market, 10_000), 22, 23.dp)
                            }
                        }
                    }
                }

                Text(
                    stringResource(R.string.cash_pool_tasks),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Start)
                        .onPlaced { tasksOffset = it.positionInParent().y.roundToInt() }
                        .padding(start = 3.dp, top = 14.dp, bottom = 11.dp),
                )
                CashPoolTaskPanel(
                    tasks = visible.tasks,
                    joined = visible.joined,
                    canJoin = canJoin,
                    settled = settled,
                    formatter = formatter,
                    multiplierFormatter = multiplierFormatter,
                    onClaimTask = onClaimTask,
                )
            }
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .fillMaxWidth().heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (canJoin) PoolJoinGradient else PoolActionGradient)
                    .clickable(enabled = !deferPeriodRefresh && !joining && joinDialog == null, role = Role.Button) {
                        // 弹窗窗口生效前，底部操作已经切换到继续观看。也要挡住这时的连点。
                        if (joining || joinDialog != null) return@clickable
                        when {
                            settled -> onClaimPrize(visible.periodId)
                            canJoin -> {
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
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!settled && !canJoin) {
                    Image(
                        painterResource(R.drawable.ic_withdraw_continue_play),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    stringResource(when {
                        settled -> R.string.cash_pool_claim_cash
                        canJoin -> R.string.cash_pool_join_now
                        else -> R.string.withdraw_success_continue_watching
                    }),
                    fontSize = 14.sp,
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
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
private fun CashPoolHero(amount: String, participants: String, duration: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Image(
                painterResource(R.drawable.reward_cash_pool_hero),
                contentDescription = null,
                modifier = Modifier.padding(top = 40.dp).widthIn(max = 258.dp).fillMaxWidth().height(155.dp),
            )
            FittedAmountText(
                amount, PoolGold, 47.sp, FontWeight.Black,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
        Row(
            Modifier.padding(top = 7.dp)
                .background(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color(0x804218D7), Color.Transparent)),
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Image(
                painterResource(R.drawable.reward_cash_pool_participants),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(stringResource(R.string.cash_pool_participants, participants), color = DimText, fontSize = 13.sp)
        }
        val countdown = stringResource(R.string.cash_pool_countdown, duration)
        val timeStart = countdown.indexOf(duration)
        Text(
            text = buildAnnotatedString {
                if (timeStart < 0) {
                    append(countdown)
                } else {
                    append(countdown.substring(0, timeStart))
                    withStyle(SpanStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)) {
                        append(duration)
                    }
                    append(countdown.substring(timeStart + duration.length))
                }
            },
            color = DimText,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun CashPoolEligibility(status: CashPoolStatus, formatter: NumberFormat) {
    val completedEpisodes = minOf(status.qualifiedEpisodes, status.qualifyingEpisodes)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.padding(top = 34.dp).then(poolPanel())
                .padding(start = 42.dp, end = 42.dp, top = 36.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.cash_pool_unlock),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                if (status.canJoin) stringResource(R.string.cash_pool_ready_to_join) else stringResource(
                    R.string.cash_pool_more_episodes, formatter.format(status.qualifyingEpisodes - completedEpisodes),
                ),
                color = DimText,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 3.dp),
            )
            Spacer(Modifier.height(14.dp))
            PoolProgress(completedEpisodes.toLong(), status.qualifyingEpisodes.toLong(), 12.dp)
            val completed = formatter.format(completedEpisodes)
            val goal = formatter.format(status.qualifyingEpisodes)
            val progress = stringResource(R.string.cash_pool_episodes, completed, goal)
            Text(
                buildAnnotatedString {
                    val index = progress.indexOf(completed)
                    if (index >= 0) {
                        append(progress.substring(0, index))
                        withStyle(SpanStyle(color = Color(0xFF9E7AFF))) { append(completed) }
                        append(progress.substring(index + completed.length))
                    } else {
                        append(progress)
                    }
                },
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (status.canJoin) {
            CashPoolOpenLockBadge(R.drawable.reward_cash_pool_ready_halo, Modifier.size(73.dp))
        } else {
            Image(painterResource(R.drawable.reward_cash_pool_lock_badge), null, Modifier.size(73.dp))
        }
    }
}

@Composable
private fun CashPoolTaskPanel(
    tasks: List<CashPoolTaskStatus>,
    joined: Boolean,
    canJoin: Boolean,
    settled: Boolean,
    formatter: NumberFormat,
    multiplierFormatter: NumberFormat,
    onClaimTask: (CashPoolTask) -> Unit,
) {
    val blocked = settled || !joined
    // 锁定和结算态用三行任务作遮罩背景。参与期间只隐藏已领取的当日签到任务。
    val rows = if (blocked) tasks.take(3) else tasks.filterNot { it.hideCheckIn }
    if (rows.isEmpty() && !blocked) return

    Box(Modifier.fillMaxWidth().clip(PanelShape).background(TaskPanel)) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (blocked) Modifier.blur(4.dp).clearAndSetSemantics {} else Modifier)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            rows.forEachIndexed { index, task ->
                if (index > 0) HorizontalDivider(color = Color.White.copy(alpha = .08f))
                CashPoolTaskRow(task, formatter, multiplierFormatter, blocked) { onClaimTask(task.task) }
            }
        }
        if (blocked) {
            Column(
                modifier = Modifier.matchParentSize().background(Color(0x382D243C)),
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painterResource(if (settled) R.drawable.reward_cash_pool_expired else R.drawable.reward_cash_pool_lock),
                    contentDescription = null,
                    modifier = Modifier.size(if (settled) 100.dp else 36.dp),
                )
                Text(
                    stringResource(when {
                        settled -> R.string.cash_pool_ended
                        canJoin -> R.string.cash_pool_tasks_locked_until_join
                        else -> R.string.cash_pool_locked
                    }),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun CashPoolTaskRow(
    task: CashPoolTaskStatus,
    formatter: NumberFormat,
    multiplierFormatter: NumberFormat,
    blocked: Boolean,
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
        CashPoolTask.WATCH_TIME -> R.drawable.reward_cash_pool_watch
        CashPoolTask.WATCH_EPISODES -> R.drawable.reward_cash_pool_episodes
        CashPoolTask.FULL_DRAMA -> R.drawable.reward_cash_pool_drama
        CashPoolTask.CHECK_IN -> R.drawable.tasks_checkin_calendar
        CashPoolTask.RING -> R.drawable.tasks_checkin_floating_coin
        CashPoolTask.BOX -> R.drawable.tasks_chest
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (task.task) {
            CashPoolTask.WATCH_TIME, CashPoolTask.WATCH_EPISODES, CashPoolTask.FULL_DRAMA -> {
                Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(44.dp))
            }
            else -> {
                Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF302546)), contentAlignment = Alignment.Center) {
                    Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(23.dp))
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    "${formatter.format(task.progress / unit)}/$goalText",
                    color = Color(0xFF9F97AB),
                    fontSize = 10.sp,
                )
            }
            PoolProgress(task.progress, task.goal, 6.dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    "+" + multiplierFormatter.format(task.multiplier),
                    color = Color(0xFF362360),
                    fontSize = 11.sp,
                    modifier = Modifier.clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFFE3D3FF), Color(0xFFBEA1F8))))
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                )
                task.baseCoins?.let { coins ->
                    Box(Modifier.width(1.dp).height(14.dp).background(Color.White.copy(alpha = .20f)))
                    RewardCoinIcon(Modifier.size(16.dp))
                    Text("+" + formatter.format(coins), color = PoolGold, fontSize = 12.sp)
                }
            }
        }
        val claimable = task.claimable && !blocked
        Box(
            Modifier.widthIn(min = 76.dp, max = 112.dp).heightIn(min = 32.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (claimable) PoolPurple else Color(0xFF3C3359))
                .clickable(enabled = claimable, role = Role.Button, onClick = onClaim)
                .padding(horizontal = 9.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.tasks_claim), color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PoolProgress(value: Long, goal: Long, height: Dp) {
    LinearProgressIndicator(
        progress = { (value.toDouble() / goal).toFloat().coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(height),
        color = PoolPurple,
        trackColor = Color(0xFF493F57),
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

private fun poolPanel(): Modifier = Modifier.fillMaxWidth().clip(PanelShape)
    .background(Color(0xFF190E2E))
    .background(
        Brush.verticalGradient(
            0f to Color(0x58634499), .25f to Color.Transparent,
            .75f to Color.Transparent, 1f to Color(0x58634499),
        ),
    )
    .background(
        Brush.horizontalGradient(
            0f to Color(0x58634499), .08f to Color.Transparent,
            .92f to Color.Transparent, 1f to Color(0x58634499),
        ),
    )
    .border(1.dp, Color(0xFF603D96), PanelShape)

@Composable
private fun PoolValueLabel(label: String) {
    Text(label, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center)
}

@Composable
private fun PrizeAmount(amount: String, size: Int, iconSize: Dp) {
    val amountSize = size.sp
    val measured = rememberTextMeasurer().measure(
        amount, TextStyle(fontSize = amountSize, fontWeight = FontWeight.Bold), softWrap = false,
    )
    val labelWidth = with(LocalDensity.current) { measured.size.width.toDp() }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        Image(painterResource(R.drawable.ic_reelperks_dollar), contentDescription = null, modifier = Modifier.size(iconSize))
        FittedAmountText(
            amount, PoolGold, amountSize, FontWeight.Bold,
            modifier = Modifier.width(labelWidth),
        )
    }
}
