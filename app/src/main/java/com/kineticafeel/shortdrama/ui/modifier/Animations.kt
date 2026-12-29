package com.kineticafeel.shortdrama.ui.modifier

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 当节点首次「进入视口」时回调一次（之后不再触发）。
 *
 * 适用于放在 verticalScroll 的 Column 里、一开始就被全部组合的内容：用它把动画推迟到
 * 内容真正滑到可见区域时再播放，而不是在组合瞬间（可能还在屏幕外）就播完。
 *
 * 关键：必须用 positionInWindow()（不裁剪）判断，而不是 boundsInWindow()——
 * 后者会把屏幕外节点裁剪成空矩形、top 读成 0，导致离屏节点在组合瞬间就误判为可见。
 */
fun Modifier.onEnterViewport(onEnter: () -> Unit): Modifier = composed {
    val viewportPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenHeightDp.dp.toPx()
    }
    var fired by remember { mutableStateOf(false) }
    onGloballyPositioned { coords ->
        // 顶端滑进视口(留 8% 提前量)即视为可见。positionInWindow 随滚动实时变化。
        if (!fired && coords.positionInWindow().y < viewportPx * 0.92f) {
            fired = true
            onEnter()
        }
    }
}

/**
 * 首次进入视口时「淡入 + 上浮」一次（之后不再重复）。
 * 滑到下方的内容同样会在进入屏幕时才播放，解决「首屏就播完、滑到时已无动画」的问题。
 *
 * @param colIndex 元素在所在行的列号，让同一行元素自左而右错峰浮现（每列 +70ms）。
 */
fun Modifier.enterOnVisible(colIndex: Int): Modifier = composed {
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(visible) {
        if (visible) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 420,
                    delayMillis = colIndex * 70,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
    }

    onEnterViewport { visible = true }
        .graphicsLayer {
            alpha = progress.value
            // 从下方 24dp 处上浮到位
            translationY = (1f - progress.value) * with(density) { 24.dp.toPx() }
        }
}

/**
 * 首次进入视口时，让一束白色高光从左到右扫过一次（之后不再重复）。
 * 用 drawWithContent + 平移的线性渐变实现，以 SrcAtop 只叠加在原内容上。
 *
 * 注意：要让高光扫过整个填充区域（而不只是文字），需把本修饰符放在 background 之前，
 * 这样离屏图层捕获到的内容才包含背景填充。
 */
fun Modifier.shimmerOnce(): Modifier = composed {
    val progress = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            progress.animateTo(
                targetValue = 1f,
                // 入场落定后再扫光，形成“先浮现、后扫光”两段节奏
                animationSpec = tween(durationMillis = 1100, delayMillis = 480, easing = FastOutSlowInEasing),
            )
        }
    }
    onEnterViewport { visible = true }
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            // 一束斜向白色高光扫过
            val sweep = size.width * 1.4f
            val start = -sweep + progress.value * (size.width + sweep)
            val brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = 0.0f),
                    Color.White.copy(alpha = 0.9f),
                    Color.White.copy(alpha = 0.0f),
                    Color.Transparent,
                ),
                start = Offset(start, 0f),
                end = Offset(start + sweep, size.height),
            )
            drawRect(brush = brush, blendMode = BlendMode.SrcAtop)
        }
}

/**
 * 首次进入视口后，让一束白色高光周期性从左到右扫过。
 * 与 [shimmerOnce] 使用同一套斜向高光视觉，只在组件当前位于视口内时循环。
 *
 * 注意：要让高光扫过整个填充区域（而不只是文字），需把本修饰符放在 background 之前。
 */
fun Modifier.shimmerLoop(
    durationMillis: Int = 1800,
    intervalMillis: Int = 2600,
    highlightAlpha: Float = 0.9f,
): Modifier = composed {
    val viewportPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenHeightDp.dp.toPx()
    }
    val progress = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(visible, durationMillis, intervalMillis) {
        if (!visible) {
            progress.snapTo(0f)
            return@LaunchedEffect
        }

        while (true) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = durationMillis, easing = FastOutSlowInEasing),
            )
            delay(intervalMillis.toLong())
        }
    }

    onGloballyPositioned { coords ->
        val y = coords.positionInWindow().y
        val nowVisible = y < viewportPx && y + coords.size.height > 0f
        if (visible != nowVisible) {
            visible = nowVisible
        }
    }
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val sweep = size.width * 1.4f
            val start = -sweep + progress.value * (size.width + sweep)
            val brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = 0.0f),
                    Color.White.copy(alpha = highlightAlpha.coerceIn(0f, 1f)),
                    Color.White.copy(alpha = 0.0f),
                    Color.Transparent,
                ),
                start = Offset(start, 0f),
                end = Offset(start + sweep, size.height),
            )
            drawRect(brush = brush, blendMode = BlendMode.SrcAtop)
        }
}

/* ======================= 页面打开时的级联入场 ======================= */
/*
 * 与本文件上方的 [enterOnVisible] / [enterOnVisible] 系列区分：
 *   · enterOnVisible / enterOnVisible 驱动：由「滚动进视口」驱动，适合长列表逐项浮现；
 *   · 下面这套 enterCascade / popIn：由「页面打开」驱动，整屏自上而下级联播放一次，
 *     适合进入一个新页面 / 全屏 overlay 时的入场。两者共用同一观感（FastOutSlowInEasing、
 *     alpha + 上浮），风格统一。
 *
 * 用法（典型）：
 *   val play = rememberEnterPlay()                       // 进入后下一帧触发，只播一次
 *   Column {
 *       Header(Modifier.enterCascade(order = 0, play = play))
 *       BalanceText(Modifier
 *           .enterCascade(order = 1, play = play)
 *           .popIn(order = 1, play = play, fromScale = 0.6f))   // 焦点元素额外弹性冒头
 *       grid.forEachIndexed { row, col -> Card(
 *           Modifier.enterCascade(order = 2 + row + col, play = play)) }  // 网格对角线波浪
 *       CtaButton(Modifier
 *           .enterCascade(order = 9, play = play)
 *           .popIn(order = 9, play = play, fromScale = 0.85f))
 *   }
 */

/** 级联入场默认时序参数。调小 [StaggerMs] 更克制、调大更舒缓。 */
object EnterCascade {
    const val RiseDp = 28f        // 上浮起始位移
    const val DurationMs = 460    // 单个区块淡入时长
    const val StaggerMs = 80      // 相邻 order 的错峰间隔
}

/**
 * 进入页面后下一帧翻 true 的触发标志，整套入场据此只播一次。
 *
 * 用普通 remember（非 saveable）：配置变更（旋转等）后随内部 Animatable 一起重置重播，
 * 避免「标志恢复为 true 而 Animatable 归 0、动画不再触发导致元素卡在透明」。
 */
@Composable
fun rememberEnterPlay(): Boolean {
    var play by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { play = true }
    return play
}

/**
 * 级联入场修饰符：[play] 为 true 时「淡入 + 从下方上浮归位」播放一次。
 * [order] 越大延迟越久，形成自上而下的级联；网格可用 (行+列) 作 order 得到对角线波浪。
 * 用 graphicsLayer 逐帧只重绘、不重组。
 *
 * @param order      出场次序（× [staggerMs] 即该元素的起始延迟）
 * @param play       是否开始播放（通常来自 [rememberEnterPlay]）
 * @param riseDp     上浮起始位移，默认 [EnterCascade.RiseDp]
 * @param durationMs 单个区块时长，默认 [EnterCascade.DurationMs]
 * @param staggerMs  相邻 order 的错峰间隔，默认 [EnterCascade.StaggerMs]
 */
fun Modifier.enterCascade(
    order: Int,
    play: Boolean,
    riseDp: Float = EnterCascade.RiseDp,
    durationMs: Int = EnterCascade.DurationMs,
    staggerMs: Int = EnterCascade.StaggerMs,
): Modifier = composed {
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    LaunchedEffect(play) {
        if (play) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = durationMs,
                    delayMillis = order * staggerMs,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * with(density) { riseDp.dp.toPx() }
    }
}

/**
 * 焦点「弹性冒头」修饰符：在 [order] 对应的延迟后用 spring 从 [fromScale] 缩放到 1，带回弹。
 * 叠加在 [enterCascade] 之上，用于 1~2 个视觉焦点（金额、主 CTA）让其更「跳」。
 * [fromScale] 越小冒头越夸张（焦点 0.6、普通强调 0.85 是常用区间）。
 */
fun Modifier.popIn(
    order: Int,
    play: Boolean,
    fromScale: Float = 0.7f,
    staggerMs: Int = EnterCascade.StaggerMs,
): Modifier = composed {
    val scale = remember { Animatable(if (play) fromScale else 1f) }
    LaunchedEffect(play) {
        if (play) {
            delay(order * staggerMs.toLong())
            scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
            )
        }
    }
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/* ======================= 可签到图标晃动 ======================= */

/**
 * 「铃铛式」摆动修饰符：[active] 为 true 时，元素绕底部锚点像被拨动的铃铛左右摆一阵、
 * 再静止歇一拍，循环往复；[active] 为 false 时保持不动、不占用动画帧。
 *
 * 用于签到「当前可签」那一格的图标，吸引用户点击。刻意「晃一阵→歇一拍」而非持续抖动，
 * 避免长时间停留在 Tasks 页时的视觉疲劳。旋转锚点设在图标下沿（pivot y=1），摆动更像挂件。
 *
 * @param maxAngle 单侧最大摆角（度）。默认 12°。
 * @param shakeMillis 一轮摆动时长；[restMillis] 为两轮之间的静止时长。
 */
fun Modifier.wiggleLoop(
    active: Boolean,
    maxAngle: Float = 12f,
    shakeMillis: Int = 700,
    restMillis: Int = 1100,
): Modifier = composed {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(active, maxAngle, shakeMillis, restMillis) {
        if (!active) {
            angle.snapTo(0f)
            return@LaunchedEffect
        }
        while (true) {
            // 一轮：0 → 右 → 左 → 右(衰减) → 归位，模拟被拨动后逐渐收敛的摆动。
            angle.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = shakeMillis
                    0f at 0
                    maxAngle at (shakeMillis * 15 / 100) using FastOutSlowInEasing
                    -maxAngle at (shakeMillis * 40 / 100) using FastOutSlowInEasing
                    maxAngle * 0.6f at (shakeMillis * 62 / 100) using FastOutSlowInEasing
                    -maxAngle * 0.3f at (shakeMillis * 82 / 100) using FastOutSlowInEasing
                    0f at shakeMillis using FastOutSlowInEasing
                },
            )
            delay(restMillis.toLong())
        }
    }
    graphicsLayer {
        rotationZ = angle.value
        // 锚点落在图标底部中心，摆动像悬挂的铃铛而非绕心自转。
        transformOrigin = TransformOrigin(0.5f, 1f)
    }
}
