package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.theme.WithdrawGoldEnd
import com.kineticafeel.shortdrama.ui.theme.WithdrawGoldStart
import com.kineticafeel.shortdrama.ui.theme.WithdrawText

/**
 * 悬浮「Withdraw」金币按钮。
 *
 * 动效（纯 Compose，无需 Lottie 资源）：
 *  - 常驻吸睛：宝箱上下漂浮 + 周期性以底部为轴摇摆 + 金色光晕呼吸 + 胶囊高光扫过
 *  - 滑动时（[scrollState] 正在滚动）整体滑出右侧并淡出，列表停下后再滑回
 *
 * 所有动画值都在 graphicsLayer / draw 阶段读取，逐帧只触发重绘、不触发重组。
 */
@Composable
fun WithdrawButton(
    scrollState: ScrollableState,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current

    // —— 滑动时滑出右侧、停下再滑回 ——
    val hidden = scrollState.isScrollInProgress
    val hideOffset by animateDpAsState(
        targetValue = if (hidden) 96.dp else 0.dp,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "withdrawHideOffset",
    )
    val hideAlpha by animateFloatAsState(
        targetValue = if (hidden) 0f else 1f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "withdrawHideAlpha",
    )

    // —— 常驻吸睛动画 ——
    val transition = rememberInfiniteTransition(label = "withdrawIdle")
    val bob by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bob",
    )
    val glow by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glow",
    )
    // 大部分时间静止，每 ~3.2s 快速摇摆一次衰减归零
    val wiggle by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 3200
                0f at 0
                0f at 2200
                1f at 2320
                -0.8f at 2460
                0.5f at 2600
                -0.25f at 2740
                0f at 2900
                0f at 3200
            },
        ),
        label = "wiggle",
    )
    // 高光在左侧外静止，每 ~2.8s 扫过胶囊一次
    val shine by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 2800
                0f at 0
                0f at 1300
                1f at 2300
                1f at 2800
            },
        ),
        label = "shine",
    )

    Column(
        modifier = modifier
            .graphicsLayer {
                translationX = with(density) { hideOffset.toPx() }
                alpha = hideAlpha
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(width = 64.dp, height = 60.dp),
            contentAlignment = Alignment.Center,
        ) {
            // 金色光晕：随呼吸缩放 / 明灭（画在宝箱后面）
            Box(
                Modifier
                    .size(86.dp)
                    .graphicsLayer {
                        val s = 0.9f + glow * 0.18f
                        scaleX = s
                        scaleY = s
                        alpha = 0.35f + glow * 0.4f
                    }
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                WithdrawGoldStart.copy(alpha = 0.55f),
                                WithdrawGoldStart.copy(alpha = 0f),
                            ),
                        )
                    )
            )
            // 宝箱：上下漂浮 + 以底部为轴摇摆
            Image(
                painter = painterResource(R.mipmap.withdraw_chest),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (bob - 0.5f) * 2f * with(density) { 3.dp.toPx() }
                        rotationZ = wiggle * 7f
                        transformOrigin = TransformOrigin(0.5f, 0.85f)
                    },
                contentScale = ContentScale.Fit,
            )
        }

        // Withdraw 胶囊：周期性高光扫过整个胶囊
        Box(
            modifier = Modifier
                .offset(y = (-12).dp)
                .clip(RoundedCornerShape(100))
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val band = size.width * 0.6f
                    val x = -band + shine * (size.width + band)
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.65f),
                                Color.Transparent,
                            ),
                            start = Offset(x, 0f),
                            end = Offset(x + band, size.height),
                        ),
                        blendMode = BlendMode.SrcAtop,
                    )
                }
                .background(Brush.horizontalGradient(listOf(WithdrawGoldStart, WithdrawGoldEnd)))
                .border(1.dp, Color.White, RoundedCornerShape(100))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(
                text = stringResource(R.string.withdraw),
                color = WithdrawText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
