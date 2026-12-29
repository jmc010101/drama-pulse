package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * 可复用的沉浸式轮播。
 *
 * 特性：
 *  - 无限循环 + 自动翻页（[autoAdvanceMillis]），用户拖动会暂停并重置计时
 *  - 翻页用「弧形揭示」过渡：相邻页从一侧带弧形边界揭示出来（见 [RevealShape]）
 *  - 手势可随时打断正在跑的落定/回弹动画，方向由 offset 符号天然决定
 *  - 底部自带轮播指示点
 *  - [overlay] 插槽用于叠加页面专属内容（遮罩、顶栏等），绘制在图片之上、指示点之下
 *
 * @param images 轮播图片 URL 列表
 */
@Composable
fun BannerCarousel(
    images: List<String>,
    modifier: Modifier = Modifier,
    height: Dp = 422.dp,
    autoAdvanceMillis: Long = 4000,
    indicatorBottomPadding: Dp = 24.dp,
    onClick: (Int) -> Unit = {},
    onImpression: (Int) -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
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
    val currentIndexState = rememberUpdatedState(currentIndex)
    val mag = abs(offset)                        // 揭示进度 0→1
    val fromRight = offset > 0f                   // 顶层从哪侧揭示
    val topIndex = if (offset >= 0f) current + 1 else current - 1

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

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val density = LocalDensity.current

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { onClick(currentIndexState.value) }
                }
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
            // 底层：当前页，始终完整、固定不动
            CarouselImage(
                url = images[((current % pageCount) + pageCount) % pageCount],
                modifier = Modifier.fillMaxSize(),
            )

            // 顶层：相邻页，用带弧形的边界从一侧揭示。offset==0 时不画。
            if (offset != 0f) {
                val arcPx = with(density) { 40.dp.toPx() } * sin(mag * Math.PI.toFloat())
                CarouselImage(
                    url = images[((topIndex % pageCount) + pageCount) % pageCount],
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(1f)
                        .clip(RevealShape(mag, fromRight, arcPx)),
                )
            }
        }

        // 页面专属叠加层（遮罩 / 顶栏等）
        overlay()

        CarouselIndicator(
            count = pageCount,
            activeIndex = currentIndex,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = indicatorBottomPadding),
        )
    }
}

@Composable
private fun CarouselImage(url: String, modifier: Modifier = Modifier) {
    DramaCover(
        url = url,
        contentDescription = null,
        modifier = modifier,
        alignment = Alignment.TopCenter,
    )
}

@Composable
private fun CarouselIndicator(
    count: Int,
    activeIndex: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val active = index == activeIndex
            // 选中项变宽，切换时带动画
            val barWidth by animateDpAsState(
                targetValue = if (active) 14.dp else 8.dp,
                label = "indicatorWidth",
            )
            Box(
                Modifier
                    .height(3.dp)
                    .width(barWidth)
                    .clip(RoundedCornerShape(100))
                    .background(if (active) Color.White else Color(0xFF808080))
            )
        }
    }
}

/**
 * 轮播「揭示」动画用的裁剪形状：把上层(进入中)的页面从一侧揭示出来，
 * 揭示边界不是竖直线，而是一条凸出的弧线（类似一道弧形的幕布边）。
 *
 * @param fraction 揭示进度，0 = 完全未揭示（0 宽），1 = 完全揭示（铺满）
 * @param fromRight true = 从右侧揭示，false = 从左侧揭示
 * @param arc      弧线中部相对边界的水平凸出量（px），翻页中途最大、两端为 0
 */
private class RevealShape(
    private val fraction: Float,
    private val fromRight: Boolean,
    private val arc: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val w = size.width
        val h = size.height
        val f = fraction.coerceIn(0f, 1f)
        val path = Path().apply {
            if (fromRight) {
                // 从右侧揭示：已显示的是右边这块，左边界 x 从 w 推到 0，并向左凸出弧形
                val edgeX = (1f - f) * w
                moveTo(edgeX, 0f)
                quadraticTo(edgeX - 2f * arc, h / 2f, edgeX, h)
                lineTo(w, h)
                lineTo(w, 0f)
            } else {
                // 从左侧揭示：已显示的是左边这块，右边界 x 从 0 推到 w，并向右凸出弧形
                val edgeX = f * w
                moveTo(edgeX, 0f)
                quadraticTo(edgeX + 2f * arc, h / 2f, edgeX, h)
                lineTo(0f, h)
                lineTo(0f, 0f)
            }
            close()
        }
        return Outline.Generic(path)
    }
}
