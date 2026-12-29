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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Figma 转盘导出含不对称的透明留白。以金色圆环实测圆心为旋转轴和奖项定位基准。
private const val WheelCenterX = .498f
private const val WheelCenterY = .482f

/** Figma 327:72。中奖位置由已提交的抽奖记录决定，动画结束后才切换到账展示。 */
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
                    .background(Brush.verticalGradient(listOf(Color(0xFFCEB9F1), Color(0xFFFBF8FD))))
                    .verticalScroll(rememberScrollState())
                    .padding(top = 20.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().heightIn(min = 43.dp), contentAlignment = Alignment.TopCenter) {
                    Image(
                        painterResource(R.drawable.reward_spin_laurels),
                        contentDescription = null,
                        modifier = Modifier.padding(top = 3.dp).fillMaxWidth(.93f).height(43.dp),
                    )
                    FittedAmountText(
                        stringResource(R.string.reward_spin_title),
                        Color(0xFF4C14D3), 28.sp, FontWeight.Black,
                        modifier = Modifier.fillMaxWidth(.71f), textAlign = TextAlign.Center,
                    )
                }
                SpinCountdown(resetIn)
                PrizeWheel(prizes, angle.asState())
                SpinPrizeRibbon(maxPrize)
                Text(
                    stringResource(R.string.reward_spin_daily, walletCoinNumber(dailyLimit.toLong())),
                    fontSize = 13.sp,
                    color = Color(0xFF666666),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                SpinAction(spinActionState(busy, winningIndex, remainingToday), onSpin)
                Text(
                    stringResource(R.string.reward_spin_later),
                    color = Color(0xFF89858D),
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
                        painterResource(R.drawable.reward_spin_close),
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
            .background(Brush.verticalGradient(listOf(Color(0xFF713BFA), Color(0xFF9046F5))))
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
    val colors = if (state != SpinActionState.DISABLED) listOf(Color(0xFF875DF7), Color(0xFF5D26ED))
    else listOf(Color(0xFFAA9CC4), Color(0xFF9B8CB9))
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 5.dp)
            .heightIn(min = 46.dp)
            .shadow(5.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(colors))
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
        Image(
            painterResource(R.drawable.reward_spin_ribbon),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds,
        )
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
                shadow = Shadow(color = Color(0x70431A83), blurRadius = 3f),
            ),
            modifier = Modifier.padding(horizontal = maxWidth * .12f, vertical = 4.dp),
        )
    }
}

@Composable
private fun PrizeWheel(prizes: List<String>, rotation: State<Float>) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(315f / 262f)) {
        val wheelSize = maxWidth * .64f
        val sectorLight = Color(0xFFD9A4F9)
        val sectorDark = Color(0xFF9A45E6)
        Image(
            painterResource(R.drawable.reward_spin_light),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds,
        )
        Image(
            painterResource(R.drawable.reward_spin_coins),
            contentDescription = null,
            modifier = Modifier.align(Alignment.BottomStart).offset(x = maxWidth * .087f, y = -maxWidth * .015f)
                .size(maxWidth * .259f),
        )
        Image(
            painterResource(R.drawable.reward_spin_cash),
            contentDescription = null,
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = -maxWidth * .10f, y = -maxWidth * .007f)
                .size(maxWidth * .24f),
        )
        Image(
            painterResource(R.drawable.reward_spin_base),
            contentDescription = null,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(.52f),
            contentScale = ContentScale.FillWidth,
        )
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = maxWidth * .087f).size(wheelSize)
                .graphicsLayer {
                    // 每帧只更新轮盘图层，避免重新布局。指针和底座保持固定。
                    transformOrigin = TransformOrigin(WheelCenterX, WheelCenterY)
                    rotationZ = rotation.value
                },
        ) {
            Image(
                painterResource(R.drawable.reward_spin_wheel),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier.matchParentSize().absoluteOffset(
                    x = wheelSize * (WheelCenterX - .5f),
                    y = wheelSize * (WheelCenterY - .5f),
                ),
                contentAlignment = Alignment.Center,
            ) {
                if (prizes.size != 6) {
                    // 保留素材的灯圈和星形轮芯，扇区与当前市场的奖项数量对应。
                    Canvas(Modifier.fillMaxSize(.837f)) {
                        val sweep = 360f / prizes.size
                        prizes.indices.forEach { index ->
                            drawArc(
                                if (index % 2 == 0) sectorLight else sectorDark,
                                -90f - sweep / 2f + index * sweep, sweep + .03f, useCenter = true,
                            )
                        }
                    }
                    Image(
                        painterResource(R.drawable.reward_spin_wheel_hub),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(.34f),
                    )
                }
                prizes.forEachIndexed { index, value ->
                    val radians = 2 * PI * index / prizes.size - PI / 2
                    val radius = wheelSize * .294f
                    val labelWidth = wheelSize * if (prizes.size > 8) .20f else .32f
                    FittedAmountText(
                        value, if (index % 2 == 0) Color(0xFF4A0B8C) else Color.White,
                        if (prizes.size > 8) 12.sp else 17.sp, FontWeight.Bold,
                        modifier = Modifier.size(width = labelWidth, height = 24.dp).absoluteOffset {
                            IntOffset((radius.toPx() * cos(radians)).roundToInt(), (radius.toPx() * sin(radians)).roundToInt())
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Image(
            painterResource(R.drawable.reward_spin_pointer),
            contentDescription = null,
            modifier = Modifier.align(Alignment.TopCenter).absoluteOffset(x = wheelSize * (WheelCenterX - .5f))
                .padding(top = 4.dp)
                .size(width = maxWidth * .113f, height = maxWidth * .15f),
        )
    }
}
