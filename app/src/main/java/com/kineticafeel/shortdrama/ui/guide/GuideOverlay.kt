package com.kineticafeel.shortdrama.ui.guide

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.kineticafeel.shortdrama.ui.theme.BadgeOrange
import com.kineticafeel.shortdrama.ui.theme.BadgePink
import kotlinx.coroutines.delay

/** 引导层展示后多少毫秒内不响应关闭点击（吞掉第三方注入的穿透点击）。 */
private const val GuideTapGuardDelayMillis = 500L

/**
 * 引导层点击防「幽灵点击」守卫（同 NewUserRewardDialog 的领取按钮守卫）：
 * 开屏广告等第三方 Activity 覆盖本页时可能注入穿透点击（实测会精准落在可点位上），
 * 仅当宿主 Activity 处于 RESUMED（用户真正看得到引导）且引导已展示片刻后才允许关闭。
 */
@Composable
fun rememberGuideTapGuard(): () -> Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var interactive by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(GuideTapGuardDelayMillis)
        interactive = true
    }
    return { interactive && resumed }
}

/** 引导气泡的尾巴朝向：底部左侧向下，指向下方卡片。 */
enum class GuideBubbleTail { BottomStart }

private val BubbleCorner = 16.dp
private val TailDepth = 8.dp     // 尾巴凸出高度
private val TailBreadth = 16.dp  // 尾巴底边宽度
private val TailInset = 28.dp    // 尾巴中心距气泡起始边的距离

/**
 * 首页首次引导的营销气泡：粉→橙横向渐变圆角矩形 + 指向高亮目标的三角尾巴（Figma 2575-9 的
 * bg 素材用代码复刻，文案随多语言自适应宽高）。[content] 排进已留好尾巴避让的内边距中。
 */
@Composable
fun GuideBubble(
    tail: GuideBubbleTail,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .drawBehind {
                val depth = TailDepth.toPx()
                val breadth = TailBreadth.toPx()
                val inset = TailInset.toPx()
                val corner = CornerRadius(BubbleCorner.toPx())
                val brush = Brush.horizontalGradient(listOf(BadgePink, BadgeOrange))
                when (tail) {
                    GuideBubbleTail.BottomStart -> {
                        val rectH = size.height - depth
                        drawRoundRect(brush = brush, size = Size(size.width, rectH), cornerRadius = corner)
                        drawPath(
                            Path().apply {
                                moveTo(inset - breadth / 2f, rectH)
                                lineTo(inset + breadth / 2f, rectH)
                                lineTo(inset, rectH + depth)
                                close()
                            },
                            brush = brush,
                        )
                    }
                }
            }
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = 14.dp + TailDepth,
            ),
        content = content,
    )
}
