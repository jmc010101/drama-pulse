package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 首页轮播。整行可滑动，只有当前页参与点击和曝光。 */
@Composable
fun BannerCarousel(
    images: List<String>,
    modifier: Modifier = Modifier,
    autoAdvanceMillis: Long = 4000,
    onClick: (Int) -> Unit = {},
    onImpression: (Int) -> Unit = {},
) {
    val pageCount = images.size
    val scope = rememberCoroutineScope()

    // 当前停留页（底层），用大整数中段，左右都能无限翻。
    var current by remember { mutableIntStateOf(Int.MAX_VALUE / 2) }
    // 有符号偏移 -1..1，唯一真相：
    //   >0 = 正在看下一页(顶层=current+1，从右侧弧形揭示)
    //   <0 = 正在看上一页(顶层=current-1，从左侧弧形揭示)
    //    0 = 停在 current
    // 方向由【符号】天然决定 —— 不需要方向锁，打断/反向/快速来回都不会判错方向。
    var offset by remember { mutableFloatStateOf(0f) }
    // 用户正在拖动时暂停自动轮播。
    var dragging by remember { mutableStateOf(false) }
    // 当前正在跑的落定/回弹动画，开始新手势时取消它、从当前 offset 无缝接管。
    var settleJob by remember { mutableStateOf<Job?>(null) }
    // 每次交互后自增，用来重置自动轮播的倒计时。
    var interactionTick by remember { mutableIntStateOf(0) }

    val currentIndex = ((current % pageCount) + pageCount) % pageCount

    LaunchedEffect(currentIndex) {
        onImpression(currentIndex)
    }

    // 把 offset 平滑动到目标值；若 |目标|==1 表示翻页完成，落定后归一化回 current/0。
    // durationMillis：手动松手落定用默认 300ms（跟手），自动轮播传更大的值（更舒缓）。
    suspend fun settleTo(target: Float, durationMillis: Int = 300) {
        animate(
            offset,
            target,
            animationSpec = tween(durationMillis, easing = FastOutSlowInEasing),
        ) { v, _ -> offset = v }
        if (target >= 1f) { current += 1; offset = 0f }
        else if (target <= -1f) { current -= 1; offset = 0f }
        // target==0 即回弹，offset 已是 0，无需处理
    }

    // 自动翻页：每 autoAdvanceMillis 翻一页。interactionTick 变化（手动滑动）会重启计时。
    // 自动翻页同样登记到 settleJob，保证用户随时可以打断它、无缝接管。
    LaunchedEffect(interactionTick) {
        while (true) {
            delay(autoAdvanceMillis)
            if (dragging || offset != 0f || settleJob?.isActive == true) continue
            val job = scope.launch { settleTo(1f, durationMillis = 900) } // 舒缓地翻到下一页
            settleJob = job
            job.join()
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val watchNow = stringResource(R.string.home_watch_now)
        val cardWidth = minOf(maxWidth * 0.672f, 300.dp)
        val cardHeight = cardWidth * (4f / 3f)
        val widthPx = constraints.maxWidth.toFloat()
        Box(
            Modifier
                .fillMaxWidth().height(cardHeight + 20.dp)
                .pointerInput(pageCount) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragging = true
                            tracker.resetTracking()
                            // 接管正在跑的落定/回弹动画：取消它，offset 保留当前值，无缝续拖
                            settleJob?.cancel()
                            settleJob = null
                        },
                        onDragEnd = {
                            dragging = false
                            interactionTick++
                            val vx = tracker.calculateVelocity().x   // 右正左负(px/s)
                            // 决定落点：综合“当前位置”和“甩动速度”，结果只可能是 -1 / 0 / +1
                            val target = when {
                                vx <= -800f -> 1f                    // 快速左甩 → 下一页
                                vx >= 800f -> -1f                    // 快速右甩 → 上一页
                                offset > 0.35f -> 1f                 // 已揭示过半(下一页)
                                offset < -0.35f -> -1f               // 已揭示过半(上一页)
                                else -> 0f                           // 回弹
                            }
                            settleJob = scope.launch { settleTo(target) }
                        },
                        onDragCancel = {
                            dragging = false
                            interactionTick++
                            settleJob = scope.launch { settleTo(0f) }
                        },
                    ) { change, dragAmount ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        // 向左拖(dragAmount<0) → offset 增大(看下一页)；向右拖 → offset 减小(看上一页)。
                        // 直接同步累加，符号即方向，穿过 0 自动翻向。夹在 (-1,1) 内。
                        offset = (offset - dragAmount / widthPx).coerceIn(-0.999f, 0.999f)
                    }
                },
        ) {
            val shape = RoundedCornerShape(18.dp)
            val step = with(LocalDensity.current) { (cardWidth + 11.dp).toPx() }
            val range = if (pageCount == 1) 0..0 else -2..2
            for (relative in range) {
                val distance = relative - offset
                val depth = abs(distance).coerceAtMost(1f)
                if (abs(distance) > 1.55f) continue
                val index = Math.floorMod(current + relative, pageCount)
                Box(
                    Modifier.align(Alignment.TopCenter).size(cardWidth, cardHeight)
                        .graphicsLayer {
                            translationX = step * distance
                            scaleX = 1f - 0.143f * depth
                            scaleY = scaleX
                        }
                        .clip(shape).border(1.dp, Color(0x57FFDAAF), shape)
                        .then(
                            if (relative == 0) Modifier.clickable(
                                interactionSource = null,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = watchNow,
                            ) { onClick(index) } else Modifier,
                        ),
                ) {
                    DramaCover(images[index], null, Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0.45f to Color.Transparent, 1f to Color(0xB310080D),
                    )).background(Color.Black.copy(alpha = 0.43f * depth)))
                    if (depth < 1f) {
                        Row(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)
                                .graphicsLayer { alpha = 1f - depth }
                                .background(SunsetAction, RoundedCornerShape(22.dp))
                                .height(39.dp).widthIn(min = 138.dp).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Image(painterResource(R.drawable.sunset_play), null, Modifier.size(10.dp, 14.dp))
                            Text(watchNow, fontSize = 14.sp,
                                color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
        CarouselIndicator(
            count = pageCount,
            activeIndex = currentIndex,
            modifier = Modifier
                .align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun CarouselIndicator(
    count: Int,
    activeIndex: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val active = index == activeIndex
            // 选中项变宽，切换时带动画
            val barWidth by animateDpAsState(
                targetValue = if (active) 20.dp else 5.dp,
                label = "indicatorWidth",
            )
            Box(
                Modifier
                    .height(5.dp)
                    .width(barWidth)
                    .clip(RoundedCornerShape(100))
                    .background(if (active) SunsetAction else SolidColor(Color(0xFF705A58)))
            )
        }
    }
}
