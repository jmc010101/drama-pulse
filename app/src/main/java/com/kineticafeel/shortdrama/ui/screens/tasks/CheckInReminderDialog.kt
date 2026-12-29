package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.CheckInType
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.coinCount
import com.kineticafeel.shortdrama.ui.modifier.shimmerLoop
import com.kineticafeel.shortdrama.ui.modifier.wiggleLoop
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.CardSurface
import com.kineticafeel.shortdrama.ui.theme.CoinGold
import com.kineticafeel.shortdrama.ui.theme.RewardSurface
import com.kineticafeel.shortdrama.ui.theme.SunsetAccent
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import com.kineticafeel.shortdrama.ui.theme.SunsetSelection
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import kotlinx.coroutines.launch

private val ItemHeight = 87.dp
private val CoinSize = 28.dp
private val ButtonHeight = 46.dp

@Composable
fun CheckInReminderDialog(
    days: List<CheckInDayUiState>,
    claimableDay: Int,
    pendingDrawDay: Int? = null,
    onCheckIn: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (days.isEmpty()) return

    // 入场时序：遮罩淡入、卡片淡入上浮（appear）、卡片弹性缩放（pop）、日历延迟弹出+回正（cal*）。
    val scrimAlpha = remember { Animatable(0f) }
    val appear = remember { Animatable(0f) }
    val pop = remember { Animatable(0.8f) }
    val calPop = remember { Animatable(0.45f) }
    val calRot = remember { Animatable(-14f) }
    LaunchedEffect(Unit) {
        launch { scrimAlpha.animateTo(1f, tween(220)) }
        launch { appear.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
        launch { pop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)) }
        launch {
            calPop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessVeryLow))
        }
        launch { calRot.animateTo(0f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessLow)) }
    }
    // 落定后日历持续轻微摇摆，弹框更有生气。
    val sway by rememberInfiniteTransition(label = "cal-sway").animateFloat(
        initialValue = -2f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "cal-sway",
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            // 返回键可关闭；点遮罩不关（避免误触，与项目其它奖励类弹框一致）。
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        LocalizedDialogContent {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.70f * scrimAlpha.value))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.widthIn(max = 343.dp).fillMaxWidth().graphicsLayer {
                        alpha = appear.value
                        scaleX = pop.value
                        scaleY = pop.value
                        translationY = (1f - appear.value) * 28.dp.toPx()
                    }.clip(RoundedCornerShape(22.dp)).background(RewardSurface)
                        .border(1.dp, SunsetOutline, RoundedCornerShape(22.dp)),
                ) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Image(painterResource(R.drawable.tasks_checkin_calendar), null,
                            Modifier.size(76.dp).graphicsLayer {
                                scaleX = calPop.value
                                scaleY = calPop.value
                                rotationZ = calRot.value + sway
                            })
                        Text(stringResource(R.string.tasks_daily_check_in), color = TextPrimary,
                            fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        DayGrid(days, claimableDay, pendingDrawDay)
                        CheckInNowButton(onClick = onCheckIn)
                    }
                    Image(painterResource(R.drawable.ic_close), stringResource(R.string.cd_close),
                        Modifier.align(Alignment.TopEnd).size(48.dp).noRippleClickable(onClick = onDismiss).padding(16.dp))
                }
            }
        }
    }
}

/**
 * 在弹框内重新提供「按 App 语言本地化」的 Context / Configuration。
 * [Dialog] 新建窗口后其内部 stringResource 会回退到设备语言（本机为中文），这里把 App
 * 所选语言重新 provide 回去，纠正弹框文案与 App 外部语言不一致的问题（同 LotteryDialogs /
 * WithdrawDialogs / RewardDialog 的既有做法）。
 */
@Composable
private fun LocalizedDialogContent(content: @Composable () -> Unit) {
    val appLanguage = LocalAppLanguage.current
    val baseContext = LocalContext.current
    val localizedContext = remember(baseContext, appLanguage) {
        baseContext.appLocalizedContext(appLanguage)
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedContext.resources.configuration,
        content = content,
    )
}

@Composable
private fun DayGrid(
    days: List<CheckInDayUiState>,
    claimableDay: Int,
    pendingDrawDay: Int?,
) {
    val byDay = days.associateBy { it.day }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        (1..7).chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { day ->
                    byDay[day]?.let {
                        ReminderDayItem(it, day == claimableDay, day == pendingDrawDay, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderDayItem(
    state: CheckInDayUiState,
    claimable: Boolean,
    suppressSigned: Boolean,
    modifier: Modifier,
) {
    val isUnlock = state.type == CheckInType.UNLOCK
    // 抽奖日「已签但未真正抽过」→ 不打钩（真正抽过才覆盖）。
    val isSigned = state.status == CheckInStatus.SIGNED && !suppressSigned
    val bg = if (claimable) SunsetSelection else CardSurface
    val dayColor = if (claimable) Color.White else TextSecondary

    Box(
        modifier = modifier
            .heightIn(min = ItemHeight)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, if (claimable) SunsetAccent else SunsetOutline, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = stringResource(R.string.tasks_check_in_day, state.day), color = dayColor, fontSize = 11.sp)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // 抽奖日复用 Tasks 签到卡的礼盒图，当前可签格的图标持续晃动。
                Image(
                    painter = painterResource(
                        if (isUnlock) R.drawable.tasks_gift else R.drawable.sunset_coin
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(CoinSize)
                        .wiggleLoop(active = claimable),
                )
                FittedAmountText(
                    text = coinCount(state.amount, LocalAppLanguage.current.contentTag),
                    color = CoinGold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }

        // 保留已签到金额，同时标记已领取状态。
        if (isSigned) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x44000000)),
            )
            Icon(
                painterResource(R.drawable.ic_check), null,
                Modifier.align(Alignment.BottomEnd).padding(6.dp).size(12.dp), tint = SunsetAccent,
            )
        }
    }
}

@Composable
private fun CheckInNowButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ButtonHeight)
            .clip(RoundedCornerShape(24.dp))
            // shimmer 需置于 background 之前，离屏图层才能捕获到填充做扫光。
            .shimmerLoop(highlightAlpha = 0.25f)
            .background(SunsetAction)
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.tasks_check_in_now),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
