package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.CardSurface
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetSecondary
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 中奖位置由已提交的抽奖记录决定，动画结束后才切换到账展示。 */
@Composable
internal fun ExchangeSpinDialog(
    prizes: List<String>,
    maxPrize: String,
    remainingToday: Int,
    dailyLimit: Int,
    resetIn: String,
    busy: Boolean,
    winningIndex: Int?,
    onSpin: () -> Unit,
    onDismiss: () -> Unit,
    onAnimationFinished: () -> Unit,
) {
    if (prizes.isEmpty()) return
    val angle = remember { Animatable(0f) }
    val currentFinished = rememberUpdatedState(onAnimationFinished)
    LaunchedEffect(winningIndex, prizes.size) {
        val selectedIndex = winningIndex?.takeIf { it in prizes.indices } ?: return@LaunchedEffect
        val segment = 360f / prizes.size
        angle.snapTo(0f)
        angle.animateTo(
            targetValue = 360f * 4 - segment * selectedIndex,
            animationSpec = tween(2300, easing = CubicBezierEasing(.18f, 0f, .22f, 1f)),
        )
        currentFinished.value()
    }
    val locked = busy || winningIndex != null
    WalletDialog(
        onDismissRequest = { if (!locked) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !locked, dismissOnClickOutside = false),
    ) {
        Box(Modifier.widthIn(max = 315.dp).fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(BackgroundBlack)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 20.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().heightIn(min = 43.dp), contentAlignment = Alignment.TopCenter) {
                    FittedAmountText(
                        stringResource(R.string.reward_spin_title),
                        TextPrimary, 28.sp, FontWeight.Black,
                        modifier = Modifier.fillMaxWidth(.71f), textAlign = TextAlign.Center,
                    )
                }
                SpinCountdown(resetIn)
                PrizeWheel(prizes, angle.asState())
                SpinPrizeRibbon(maxPrize)
                Text(
                    stringResource(R.string.reward_spin_daily, walletCoinNumber(dailyLimit.toLong())),
                    fontSize = 13.sp,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                SpinAction(spinActionState(busy, winningIndex, remainingToday), onSpin)
                Text(
                    stringResource(R.string.reward_spin_later),
                    color = Color(0xFFBAAEAE),
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(5.dp))
                        .clickable(enabled = !locked, role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
            if (!locked) {
                val closeLabel = stringResource(R.string.cd_close)
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-3).dp).size(36.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .semantics { contentDescription = closeLabel },
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Image(
                        painterResource(R.drawable.ic_close),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SpinCountdown(resetIn: String) {
    val countdown = stringResource(R.string.reward_spin_time, resetIn)
    val timeStart = countdown.indexOf(resetIn).takeIf { resetIn.isNotEmpty() && it >= 0 }
    Row(
        modifier = Modifier.padding(horizontal = 14.dp).clip(CircleShape)
            .background(CardSurface)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Image(painterResource(R.drawable.reward_spin_clock), contentDescription = null, modifier = Modifier.size(15.dp))
        Text(
            text = buildAnnotatedString {
                if (timeStart == null) {
                    append(countdown)
                } else {
                    append(countdown.substring(0, timeStart))
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp)) { append(resetIn) }
                    append(countdown.substring(timeStart + resetIn.length))
                }
            },
            color = Color.White,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
        )
    }
}

internal enum class SpinActionState { AVAILABLE, LOADING, DISABLED }

internal fun spinActionState(busy: Boolean, winningIndex: Int?, remainingToday: Int): SpinActionState = when {
    winningIndex != null -> SpinActionState.DISABLED
    busy -> SpinActionState.LOADING
    remainingToday > 0 -> SpinActionState.AVAILABLE
    else -> SpinActionState.DISABLED
}

@Composable
private fun SpinAction(state: SpinActionState, onSpin: () -> Unit) {
    val shape = CircleShape
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 5.dp)
            .heightIn(min = 46.dp)
            .shadow(5.dp, shape)
            .clip(shape)
            .background(if (state == SpinActionState.DISABLED) SolidColor(SunsetSecondary) else SunsetAction)
            .border(1.dp, Color.White, shape)
            .clickable(enabled = state == SpinActionState.AVAILABLE, role = Role.Button, onClick = onSpin)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state == SpinActionState.LOADING) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
        } else {
            WalletAdMark(Modifier.size(24.dp))
        }
        Text(stringResource(R.string.reward_spin_get_one), color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SpinPrizeRibbon(maxPrize: String) {
    val description = stringResource(R.string.reward_spin_win_up_to, maxPrize)
    val amountStart = description.indexOf(maxPrize).takeIf { maxPrize.isNotEmpty() && it >= 0 }
    BoxWithConstraints(Modifier.fillMaxWidth(.78f).heightIn(min = 43.dp), contentAlignment = Alignment.TopCenter) {
        Text(
            text = buildAnnotatedString {
                if (amountStart == null) {
                    append(description)
                } else {
                    append(description.substring(0, amountStart))
                    withStyle(SpanStyle(color = Color(0xFFFFD449), fontSize = 21.sp, fontWeight = FontWeight.Black)) {
                        append(maxPrize)
                    }
                    append(description.substring(amountStart + maxPrize.length))
                }
            },
            color = Color.White,
            fontSize = 13.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            style = TextStyle(
                shadow = Shadow(color = Color(0x70552610), blurRadius = 3f),
            ),
            modifier = Modifier.padding(horizontal = maxWidth * .12f, vertical = 4.dp),
        )
    }
}

@Composable
private fun PrizeWheel(prizes: List<String>, rotation: State<Float>) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) {
        val wheel = maxWidth
        Image(painterResource(R.drawable.sunset_wheel), null, Modifier.fillMaxSize())
        // 指针和外环固定。扇区中心与领取记录索引共用同一个起点和角度。
        Box(
            Modifier.align(Alignment.Center).offset(y = wheel * 0.023f).size(wheel * 0.77f)
                .graphicsLayer { rotationZ = rotation.value },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val sweep = 360f / prizes.size
                prizes.indices.forEach { index ->
                    drawArc(
                        if (index % 2 == 0) Color(0xFFFFD27B) else Color(0xFFBD2616),
                        -90f - sweep / 2f + index * sweep, sweep + .03f, useCenter = true,
                    )
                }
            }
            prizes.forEachIndexed { index, value ->
                val radians = 2 * PI * index / prizes.size - PI / 2
                val radius = wheel * .267f
                val labelWidth = wheel * minOf(.22f, 1.48f / prizes.size)
                FittedAmountText(
                    value, if (index % 2 == 0) Color(0xFF611608) else Color.White,
                    13.sp, FontWeight.Bold,
                    modifier = Modifier.width(labelWidth).absoluteOffset {
                        IntOffset((radius.toPx() * cos(radians)).roundToInt(), (radius.toPx() * sin(radians)).roundToInt())
                    },
                    textAlign = TextAlign.Center,
                )
            }
        }
        Image(painterResource(R.drawable.sunset_coin), null,
            Modifier.align(Alignment.Center).offset(y = wheel * 0.023f).size(wheel * 0.18f))
        // 只显示设计稿原插画顶部的指针层（2100:5169）。
        Box(Modifier.align(Alignment.TopCenter).size(wheel * .245f, wheel * .24f)
            .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))) {
            Image(painterResource(R.drawable.sunset_wheel), null,
                Modifier.wrapContentSize(align = Alignment.TopCenter, unbounded = true).size(wheel))
        }
    }
}
