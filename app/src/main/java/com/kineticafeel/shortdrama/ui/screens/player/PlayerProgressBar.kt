package com.kineticafeel.shortdrama.ui.screens.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kineticafeel.shortdrama.ui.theme.BufferedProgressTrack
import com.kineticafeel.shortdrama.ui.theme.PlayerProgressPurple
import com.kineticafeel.shortdrama.ui.theme.ProgressTrack

/** 缓冲扫光带宽度（占整条轨道比例）与单次扫过时长。 */
private const val BufferSweepBandFraction = 0.4f
private const val BufferSweepDurationMillis = 1100
internal val PlayerProgressBarHeight = 24.dp

/** Drags preview the new position and commit one seek when the finger is released. */
@Composable
fun PlayerProgressBar(
    positionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    isBuffering: Boolean,
    episodeKey: Any,
    onSeek: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val latestSeek by rememberUpdatedState(onSeek)
    val seekEnabled = onSeek != null && durationMs > 0
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var preview by remember(episodeKey, seekEnabled, durationMs) { mutableStateOf<Float?>(null) }
    val playFraction = preview ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFraction = if (durationMs > 0) {
        (maxOf(positionMs, bufferedPositionMs).toFloat() / durationMs).coerceIn(playFraction, 1f)
    } else {
        playFraction
    }

    // 缓冲扫光的整体透明度：淡入淡出，避免加载态切换时高光带突兀闪现/消失。
    val bufferHintAlpha by animateFloatAsState(
        targetValue = if (isBuffering) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "bufferHintAlpha",
    )

    val seekModifier = if (seekEnabled) {
        Modifier.pointerInput(episodeKey, durationMs, rtl) {
            fun fraction(x: Float): Float {
                val fromLeft = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                return if (rtl) 1f - fromLeft else fromLeft
            }

            detectHorizontalDragGestures(
                onDragStart = { preview = fraction(it.x) },
                onHorizontalDrag = { change, _ -> preview = fraction(change.position.x) },
                onDragEnd = {
                    val target = preview
                    preview = null
                    if (target != null) latestSeek?.invoke((durationMs * target.toDouble()).toLong())
                },
                onDragCancel = { preview = null },
            )
        }
    } else Modifier

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(PlayerProgressBarHeight)
            .then(seekModifier)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(playFraction, 0f..1f)
                if (seekEnabled) setProgress { progress ->
                    latestSeek?.invoke((durationMs * progress.coerceIn(0f, 1f).toDouble()).toLong())
                    true
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackWidth = maxWidth

        // 底轨
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(100))
                .background(ProgressTrack),
        )
        // 已缓冲：比未播放底轨更亮，紫色已播层会覆盖其左侧部分。
        Box(
            Modifier
                .fillMaxWidth(bufferedFraction)
                .height(3.dp)
                .clip(RoundedCornerShape(100))
                .background(BufferedProgressTrack),
        )
        // 已播
        Box(
            Modifier
                .fillMaxWidth(playFraction)
                .height(3.dp)
                .clip(RoundedCornerShape(100))
                .background(PlayerProgressPurple),
        )
        // 缓冲扫光：白色高光带横扫整条轨道（盖过底轨与已播段），循环提示加载中
        if (bufferHintAlpha > 0.01f) {
            val sweepLoop = rememberInfiniteTransition(label = "bufferSweepLoop")
            val sweepProgress by sweepLoop.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = BufferSweepDurationMillis, easing = LinearEasing),
                ),
                label = "bufferSweepProgress",
            )
            val bandWidth = trackWidth * BufferSweepBandFraction
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(100))
                    .graphicsLayer { alpha = bufferHintAlpha },
            ) {
                // 高光带从整条左侧外起步、扫到右侧外，首尾透明渐变 → 移动的「光」而非色块
                Box(
                    Modifier
                        .offset(x = (trackWidth + bandWidth) * sweepProgress - bandWidth)
                        .width(bandWidth)
                        .height(3.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.8f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
        }
        // 滑块圆点
        Box(
            Modifier
                .offset(x = trackWidth * playFraction - 4.dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(PlayerProgressPurple),
        )
    }
}
