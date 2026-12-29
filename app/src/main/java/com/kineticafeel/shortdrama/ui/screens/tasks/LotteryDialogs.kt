package com.kineticafeel.shortdrama.ui.screens.tasks

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.LotteryPrize
import com.kineticafeel.shortdrama.config.LotteryPrizeType
import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.data.CurrencyController
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.WalletDialogAction
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.CoinGold
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardCardTint
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple
import com.kineticafeel.shortdrama.ui.theme.ReelPerksTabActive
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* 入场、跑灯和结果沿用签到奖励的浅紫卡，预告沿用任务页的深紫配色。 */
private val CellBg = Color(0xFFF2F0FF)
private val CellActiveBg = Color(0xFFE6E0FF)
private val CellLabel = Color(0xFF56506A)
private val ResultPrizeText = Color(0xFF27213F)
private val Day7ChipDone = Color(0xFF302949)
private val Day7ChipCurrent = Color(0xFF4D3A88)
private val Day7ChipFuture = Color(0xFF392C5B)
private val Day7TextMuted = Color(0xFFC9BDE8)
private const val TwoPi = (PI * 2).toFloat()

/* ---- Day7 宣传框：聚焦卡片面板配色 / 几何 ---- */
private val PromoPanelTop = Color(0xFF34245A)
private val PromoPanelBottom = Color(0xFF1D162F)
private val PromoPanelBorderTop = Color(0xB99D79FF)
private val PromoPanelBorderBottom = Color(0x403F2B61)
private val PromoPanelMaxWidth = 343.dp             // 面板最大宽（含外边距前）
private val PromoGiftOverlap = 90.dp                // 礼盒压入面板顶部的偏移
private val PromoGroupLift = 72.dp                  // 整组上提量：抵消礼盒顶部溢出，让卡片本体居中略偏上
private val PromoContentTopInset = 74.dp            // 面板内容上内边距（让标题落在礼盒下沿之下）

/** 弹性入场缓动（ease-out-back，约 12% 回弹）。 */
private val EaseOutBack = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

/** 顺滑减速缓动（ease-out-cubic，用于淡入 / 位移）。 */
private val EaseOutCubicE = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

/**
 * 主时钟区间映射：把全局进度 [t]（0..1）截到子区间 [[start], [end]] 上并归一化后套 [easing]，
 * 用于分层编排各元素的入场（每个元素取自己的时间窗，实现 stagger）。
 */
private fun sub(t: Float, start: Float, end: Float, easing: Easing): Float =
    easing.transform(((t - start) / (end - start)).coerceIn(0f, 1f))

private data class PromoConfettiSpec(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val sway: Float,
    val phase: Float,
    val speed: Float,
    val rotation: Float,
    val color: Color,
)

private data class PromoStarSpec(
    val x: Float,
    val y: Float,
    val radius: Float,
    val phase: Float,
    val color: Color,
)

private data class PromoFireworkSpec(
    val x: Float,
    val y: Float,
    val radius: Float,
    val phase: Float,
    val color: Color,
)

private data class PromoMoneyBurstSpec(
    val x: Float,
    val y: Float,
    val rotation: Float,
    val delay: Float,
    val scale: Float,
)

private val PromoConfettiSpecs = listOf(
    PromoConfettiSpec(0.04f, -0.02f, 24f, 6f, 0.05f, 0.06f, 0.92f, -20f, Color(0xFFFFD33B)),
    PromoConfettiSpec(0.17f, 0.03f, 10f, 7f, 0.04f, 0.31f, 1.05f, 28f, Color(0xFFFF3D3D)),
    PromoConfettiSpec(0.40f, -0.01f, 10f, 8f, 0.04f, 0.46f, 0.88f, 24f, Color(0xFFFF4D6E)),
    PromoConfettiSpec(0.55f, 0.02f, 10f, 20f, 0.05f, 0.18f, 0.72f, 18f, Color(0xFFFFE34A)),
    PromoConfettiSpec(0.76f, -0.03f, 8f, 24f, 0.04f, 0.63f, 0.82f, -28f, Color(0xFFFFD33B)),
    PromoConfettiSpec(0.92f, 0.05f, 12f, 8f, 0.04f, 0.23f, 1.02f, 22f, Color(0xFFFF9326)),
    PromoConfettiSpec(0.28f, 0.17f, 20f, 8f, 0.03f, 0.11f, 0.76f, -16f, Color(0xFF22D6E6)),
    PromoConfettiSpec(0.86f, 0.22f, 8f, 20f, 0.03f, 0.37f, 0.92f, 38f, Color(0xFFFF3232)),
)

private val PromoStarSpecs = listOf(
    PromoStarSpec(0.28f, 0.28f, 18f, 0.08f, Color(0xFFEFF8FF)),
    PromoStarSpec(0.73f, 0.25f, 11f, 0.42f, Color(0xFFF5FFF3)),
    PromoStarSpec(0.50f, 0.11f, 8f, 0.66f, Color.White),
    PromoStarSpec(0.90f, 0.18f, 9f, 0.25f, Color(0xFFFFF7D7)),
)

private val PromoFireworkSpecs = listOf(
    PromoFireworkSpec(0.16f, 0.16f, 44f, 0.02f, Color(0xFFFF4D6E)),
    PromoFireworkSpec(0.79f, 0.17f, 52f, 0.34f, Color(0xFFFFD33B)),
    PromoFireworkSpec(0.52f, 0.29f, 38f, 0.64f, Color(0xFF22D6E6)),
)

private val PromoMoneyBurstSpecs = listOf(
    PromoMoneyBurstSpec(-42f, -34f, -18f, 0.00f, 0.42f),
    PromoMoneyBurstSpec(-18f, -52f, -8f, 0.06f, 0.48f),
    PromoMoneyBurstSpec(18f, -52f, 8f, 0.10f, 0.48f),
    PromoMoneyBurstSpec(42f, -34f, 18f, 0.16f, 0.42f),
)

/** 弹框左右贴边外边距（设计稿 343/375 ≈ 全宽减 16）。 */
private val DialogMargin = 16.dp

/** 跑灯 / 结果框禁止外部 / 返回键关闭——抽奖开始（跑灯）与结果框都不可中途关闭。 */
private val NonDismissible = DialogProperties(
    dismissOnBackPress = false,
    dismissOnClickOutside = false,
    usePlatformDefaultWidth = false,
)

/** 入场（Idle）转盘框：允许返回键关闭整条抽奖流程（点外部仍不关闭）；跑灯后切到 [NonDismissible]。 */
private val BoardDismissible = DialogProperties(
    dismissOnBackPress = true,
    dismissOnClickOutside = false,
    usePlatformDefaultWidth = false,
)

/**
 * 抽奖弹框总入口：按 [controller] 的阶段渲染对应弹框。
 *  - Idle      → 转盘框（入场，可按返回键关闭整条流程，点外部不关闭）；
 *  - Spinning  → 转盘框（跑灯，不可关闭）；
 *  - Result(won) → 中奖框 / 未中奖框（仅「Got it」关闭，回调 [onClose] 收起整条流程）。
 *
 * @param onClose 收起整条抽奖流程（由 Tasks 页收起弹框）：入场态按返回键、或结果框点「Got it」后回调。
 */
@Composable
fun LotteryDialogHost(
    controller: LotteryController,
    source: String,
    onClose: () -> Unit,
    onResultConfirmed: () -> Unit = onClose,
) {
    when (val phase = controller.phase) {
        LotteryPhase.Idle, LotteryPhase.Spinning -> LotteryBoardDialog(
            controller = controller,
            source = source,
            onClose = onClose,
        )
        is LotteryPhase.Result -> {
            val onGotIt: () -> Unit = {
                controller.dismissResult()
                onResultConfirmed()
            }
            if (phase.won) {
                LotteryWinDialog(prize = controller.config.finalPrize, onGotIt = onGotIt)
            } else {
                LotteryLoseDialog(onGotIt = onGotIt)
            }
        }
    }
}

/* ----------------------------- Day7 直播活动宣传框 ----------------------------- */

@Composable
fun Day7PromoDialog(onGotIt: () -> Unit) {
    Dialog(onDismissRequest = {}, properties = NonDismissible) {
        LocalizedDialogContent {
            EnableDialogBlurBehind(radius = 32)
            // 单主时钟（0→1）驱动整段入场编排，各元素取自己的时间窗实现分层 stagger。
            val timeline = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay(80)
                timeline.animateTo(1f, tween(durationMillis = 1250, easing = LinearEasing))
            }
            val t = timeline.value
            val anim = rememberDay7PromoAnim()

            // 各元素入场进度（区间见 plan）。
            val scrimP = sub(t, 0f, 0.16f, EaseOutCubicE)
            val panelP = sub(t, 0.04f, 0.30f, EaseOutBack)
            val giftP = sub(t, 0.10f, 0.36f, EaseOutBack)
            val titleP = sub(t, 0.28f, 0.42f, EaseOutBack)
            val titleSettle = sub(t, 0.34f, 0.66f, LinearEasing) // 落定阻尼摆动窗口
            val subtitleP = sub(t, 0.36f, 0.50f, EaseOutCubicE)
            val msgP = sub(t, 0.62f, 0.82f, EaseOutCubicE)
            val underlineDraw = sub(t, 0.72f, 0.94f, EaseOutCubicE)
            val buttonP = sub(t, 0.82f, 1f, EaseOutBack)

            // 开盖 + 喷钱：自带时长、与主时钟节奏解耦，t 越过阈值即触发。
            val chestOpen by animateFloatAsState(
                targetValue = if (t >= 0.30f) 1f else 0f,
                animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                label = "day7ChestOpen",
            )
            val moneyGush by animateFloatAsState(
                targetValue = if (t >= 0.30f) 1f else 0f,
                animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing),
                label = "day7MoneyGush",
            )

            Box(modifier = Modifier.fillMaxSize()) {
                // 强遮罩：背景任务页彻底退后。
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.72f * scrimP))
                )
                // 延续任务页的紫色高光。
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(ReelPerksRewardPurple.copy(alpha = 0.22f * scrimP), Color.Transparent),
                                radius = 620f,
                            )
                        )
                )
                // 庆祝粒子：铺满全屏、画在面板之下，作为画框。
                AnimatedCelebrationBackground(
                    intro = scrimP,
                    drift = anim.celebrationDrift,
                    twinkle = anim.sparkleTwinkle,
                    firework = anim.fireworkBurst,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationX = anim.celebrationDriftPx },
                )

                // 礼盒 + 聚焦卡片：作为整体居中，礼盒破上框。
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = -PromoGroupLift)
                        .widthIn(max = PromoPanelMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = DialogMargin),
                ) {
                    Day7PromoPanel(
                        entrance = panelP,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = PromoGiftOverlap),
                    ) {
                        Text(
                            text = stringResource(R.string.day7_promo_title),
                            color = CoinGold,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .graphicsLayer {
                                    alpha = titleP.coerceIn(0f, 1f)
                                    val s = 0.6f + 0.4f * titleP
                                    scaleX = s
                                    scaleY = s
                                    val wobble = sinFloat(titleSettle * TwoPi * 1.5f) * (1f - titleSettle)
                                    rotationZ = wobble * 4f
                                    translationX = wobble * 5.dp.toPx()
                                },
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = buildAnnotatedString {
                                append(stringResource(R.string.day7_promo_subtitle_prefix))
                                withStyle(SpanStyle(color = CoinGold)) {
                                    append(stringResource(R.string.day7_promo_subtitle_highlight))
                                }
                                append(stringResource(R.string.day7_promo_subtitle_suffix))
                            },
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            lineHeight = 18.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .graphicsLayer {
                                    alpha = subtitleP
                                    translationY = (1f - subtitleP) * 12.dp.toPx()
                                },
                        )
                        Spacer(Modifier.height(22.dp))
                        Day7PromoProgressRow(entrance = t, pulse = anim.day7Pulse)
                        Spacer(Modifier.height(24.dp))
                        Day7PromoMessage(
                            appear = msgP,
                            underlineDraw = underlineDraw,
                            shimmer = anim.underlineGlide,
                        )
                        Spacer(Modifier.height(24.dp))
                        Day7PromoCtaButton(
                            onClick = onGotIt,
                            shine = anim.buttonShine,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                                .height(47.dp)
                                .graphicsLayer {
                                    alpha = buttonP.coerceIn(0f, 1f)
                                    translationY = (1f - buttonP) * 16.dp.toPx()
                                },
                        )
                    }

                    AnimatedMoneyChest(
                        openProgress = chestOpen,
                        moneyProgress = moneyGush,
                        bobPx = anim.chestBobPx,
                        tilt = anim.chestTilt,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .width(180.dp)
                            .height(150.dp)
                            .graphicsLayer {
                                alpha = giftP.coerceIn(0f, 1f)
                                val s = 0.7f + 0.3f * giftP
                                scaleX = s
                                scaleY = s
                                translationY = (1f - giftP) * (-44).dp.toPx()
                            },
                    )
                }
            }
        }
    }
}

/**
 * Day7 宣传框使用深紫渐变、浅紫描边和顶部径向高光。
 * [entrance] 0→1 控制整卡缩放/位移/淡入；[content] 为卡内纵向内容（标题/副标题/签到格/文案/按钮）。
 * 卡片自身只给上下内边距，水平内边距由各子元素自管，便于签到格近乎贴边铺满。
 */
@Composable
private fun Day7PromoPanel(
    entrance: Float,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier
            .graphicsLayer {
                alpha = entrance.coerceIn(0f, 1f)
                val s = 0.92f + 0.08f * entrance
                scaleX = s
                scaleY = s
                translationY = (1f - entrance) * 24.dp.toPx()
            }
            .shadow(elevation = 18.dp, shape = shape, clip = false, spotColor = ReelPerksTabActive, ambientColor = Color.Black)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(PromoPanelTop, PromoPanelBottom)))
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(ReelPerksTabActive.copy(alpha = 0.20f), Color.Transparent),
                        center = Offset(size.width / 2f, 0f),
                        radius = size.width * 0.75f,
                    )
                )
            }
            .border(
                width = 1.5.dp,
                brush = Brush.verticalGradient(listOf(PromoPanelBorderTop, PromoPanelBorderBottom)),
                shape = shape,
            )
            .padding(top = PromoContentTopInset, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun AnimatedCelebrationBackground(
    intro: Float,
    drift: Float,
    twinkle: Float,
    firework: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        PromoFireworkSpecs.forEach { spec ->
            val progress = wrappedProgress(firework + spec.phase)
            drawPromoSkyFirework(
                spec = spec,
                progress = progress,
                alpha = intro,
            )
        }

        PromoConfettiSpecs.forEach { spec ->
            val progress = wrappedProgress(drift * spec.speed + spec.phase)
            val x = size.width * (spec.x + sinFloat((progress + spec.phase) * TwoPi) * spec.sway)
            val y = size.height * (spec.y + progress * 0.42f)
            val widthPx = spec.width.dp.toPx()
            val heightPx = spec.height.dp.toPx()
            val center = Offset(x, y)
            rotate(
                degrees = spec.rotation + progress * 220f,
                pivot = center,
            ) {
                drawRoundRect(
                    color = spec.color,
                    topLeft = Offset(center.x - widthPx / 2f, center.y - heightPx / 2f),
                    size = Size(widthPx, heightPx),
                    cornerRadius = CornerRadius(heightPx / 2f, heightPx / 2f),
                    alpha = intro * (0.62f + 0.28f * sinFloat((progress + 0.2f) * TwoPi)),
                )
            }
        }

        PromoStarSpecs.forEach { spec ->
            val pulse = 0.62f + 0.38f * sinFloat((twinkle + spec.phase) * TwoPi)
            val center = Offset(size.width * spec.x, size.height * spec.y)
            drawPromoStar(
                center = center,
                radius = spec.radius.dp.toPx() * (0.78f + 0.28f * pulse),
                color = spec.color,
                alpha = intro * (0.46f + 0.42f * pulse),
            )
        }
    }
}

@Composable
private fun AnimatedMoneyChest(
    openProgress: Float,
    moneyProgress: Float,
    bobPx: Float,
    tilt: Float,
    modifier: Modifier = Modifier,
) {
    val openEased = easeOutCubic(openProgress)
    val openAlpha = (openProgress / 0.24f).coerceIn(0f, 1f)
    val moneyPainter = painterResource(R.mipmap.ic_reward_money)
    val openGiftPainter = painterResource(R.mipmap.day7_promo_gift)
    Box(
        modifier = modifier.graphicsLayer {
            translationY = bobPx
            rotationZ = tilt
        },
        contentAlignment = Alignment.Center,
    ) {
        // 开盖瞬间：向外扩散的白色闪光环 + 柔光（一次性，随开盖进度自衰减）。
        val ringProgress = (openProgress / 0.6f).coerceIn(0f, 1f)
        if (ringProgress > 0f && ringProgress < 1f) {
            Canvas(Modifier.matchParentSize()) {
                val center = Offset(size.width / 2f, size.height * 0.52f)
                val maxR = size.minDimension * 0.62f
                val r = maxR * (0.25f + 0.75f * ringProgress)
                val fade = 1f - ringProgress
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.32f * fade), Color.Transparent),
                        center = center,
                        radius = r,
                    ),
                    radius = r,
                    center = center,
                )
                drawCircle(
                    color = Color.White,
                    radius = r,
                    center = center,
                    alpha = 0.5f * fade,
                    style = Stroke(width = 2.5.dp.toPx()),
                )
            }
        }
        PromoMoneyBurstSpecs.forEach { spec ->
            val localProgress = ((moneyProgress - spec.delay) / (1f - spec.delay)).coerceIn(0f, 1f)
            val eased = easeOutCubic(localProgress)
            val fade = burstAlpha(localProgress) * openAlpha
            Image(
                painter = moneyPainter,
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(28.dp)
                    .graphicsLayer {
                        alpha = fade * 0.86f
                        translationX = (spec.x * eased).dp.toPx()
                        translationY = (4f + (spec.y - 4f) * eased).dp.toPx()
                        rotationZ = spec.rotation * eased
                        scaleX = (0.84f + 0.16f * eased) * spec.scale
                        scaleY = (0.84f + 0.16f * eased) * spec.scale
                    },
                contentScale = ContentScale.Fit,
            )
        }
        Image(
            painter = openGiftPainter,
            contentDescription = null,
            modifier = Modifier
                .width(166.dp)
                .graphicsLayer {
                    alpha = openAlpha
                    translationY = (18f * (1f - openEased)).dp.toPx()
                    scaleX = 0.90f + 0.10f * openEased
                    scaleY = 0.90f + 0.10f * openEased
                },
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun Day7PromoProgressRow(entrance: Float, pulse: Float) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        (1..7).forEach { day ->
            // 左→右级联：每格相对主时钟错开 45ms，套弹性缓动逐个弹出。
            val start = 0.44f + (day - 1) * 0.045f
            val appear = sub(entrance, start, (start + 0.16f).coerceAtMost(1f), EaseOutBack)
            Day7PromoDayChip(day = day, appear = appear, pulse = pulse, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun Day7PromoDayChip(day: Int, appear: Float, pulse: Float, modifier: Modifier = Modifier) {
    val isDone = day <= 2
    val isToday = day == 3
    val isFinal = day == 7
    val bg = when {
        isToday || isFinal -> Day7ChipCurrent
        isDone -> Day7ChipDone
        else -> Day7ChipFuture
    }
    val textColor = if (isToday || isFinal) Color.White else Day7TextMuted
    val chipModifier = modifier
        .graphicsLayer {
            // 入场：从略小、下方 10px 弹出淡入（第 7 格起手更小、弹得更明显）。
            alpha = appear.coerceIn(0f, 1f)
            val base = if (isFinal) 0.55f else 0.7f
            val s = base + (1f - base) * appear
            scaleX = s
            scaleY = s
            translationY = (1f - appear) * 10.dp.toPx()
        }
        .height(62.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(bg)
        .then(
            if (isFinal) {
                Modifier.border(
                    width = 1.dp,
                    color = ReelPerksRewardCardTint.copy(alpha = 0.72f + 0.28f * pulse),
                    shape = RoundedCornerShape(8.dp),
                )
            } else {
                Modifier
            }
        )
        .graphicsLayer {
            if (isFinal) {
                scaleX = 1f + 0.035f * pulse
                scaleY = 1f + 0.035f * pulse
            }
        }

    Column(
        modifier = chipModifier.padding(horizontal = 1.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when {
            isDone -> Icon(
                painter = painterResource(R.drawable.ic_complete),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(16.dp),
            )
            isFinal -> Image(
                painter = painterResource(R.drawable.tasks_gift),
                contentDescription = null,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = 3f * pulse },
                contentScale = ContentScale.Fit,
            )
            else -> Image(
                painter = painterResource(R.drawable.reward_coin_stack),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                contentScale = ContentScale.Fit,
            )
        }
        FittedAmountText(
            text = stringResource(R.string.tasks_check_in_day, day),
            color = textColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Day7PromoMessage(appear: Float, underlineDraw: Float, shimmer: Float) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .graphicsLayer {
                alpha = appear
                translationY = (1f - appear) * 12.dp.toPx()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = buildAnnotatedString {
                append(stringResource(R.string.day7_promo_message_line1_prefix))
                withStyle(SpanStyle(color = CoinGold, fontWeight = FontWeight.Bold)) {
                    append(stringResource(R.string.day7_promo_message_line1_highlight))
                }
            },
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 32.sp,
            textAlign = TextAlign.Center,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Text(
                text = stringResource(R.string.day7_promo_message_line2_prefix),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 32.sp,
                textAlign = TextAlign.Center,
            )
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.day7_promo_message_line2_highlight),
                    color = CoinGold,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = 32.sp,
                    textAlign = TextAlign.Center,
                )
                PromoHandUnderline(
                    progress = underlineDraw,
                    shimmer = shimmer,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .offset(y = 9.dp),
                )
            }
            Text(
                text = stringResource(R.string.day7_promo_message_line2_suffix),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 32.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PromoHandUnderline(
    progress: Float,
    shimmer: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .width(118.dp)
            .height(18.dp)
            .graphicsLayer {
                // 描绘进度淡入 + 描完后随微光轻微呼吸。
                alpha = (0.2f + 0.8f * progress) * (0.86f + 0.14f * shimmer)
            },
    ) {
        val stroke = 3.2.dp.toPx()
        val path = Path().apply {
            moveTo(size.width * 0.08f, size.height * 0.70f)
            cubicTo(
                size.width * 0.28f,
                size.height * 0.24f,
                size.width * 0.54f,
                size.height * 0.22f,
                size.width * 0.74f,
                size.height * 0.52f,
            )
            cubicTo(
                size.width * 0.80f,
                size.height * 0.62f,
                size.width * 0.86f,
                size.height * 0.48f,
                size.width * 0.94f,
                size.height * 0.36f,
            )
        }
        // 按进度截取路径前段，制造「手写描出」效果。
        val measure = PathMeasure()
        measure.setPath(path, false)
        val drawn = Path()
        measure.getSegment(0f, measure.length * progress.coerceIn(0f, 1f), drawn, true)
        drawPath(
            path = drawn,
            color = ReelPerksTabActive,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

private data class Day7PromoAnim(
    val celebrationDrift: Float,
    val celebrationDriftPx: Float,
    val sparkleTwinkle: Float,
    val fireworkBurst: Float,
    val chestBobPx: Float,
    val chestTilt: Float,
    val day7Pulse: Float,
    val underlineGlide: Float,
    val buttonShine: Float,
)

@Composable
private fun rememberDay7PromoAnim(): Day7PromoAnim {
    val transition = rememberInfiniteTransition(label = "day7Promo")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing)),
        label = "celebrationDrift",
    )
    val bob by transition.animateFloat(
        initialValue = 1f,
        targetValue = -1f,
        animationSpec = infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "chestBob",
    )
    val twinkle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "sparkleTwinkle",
    )
    val firework by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2100, easing = LinearEasing)),
        label = "fireworkBurst",
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "day7Pulse",
    )
    val underline by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "underline",
    )
    val buttonShine by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 3500
                0f at 0
                0f at 600 with FastOutSlowInEasing
                1f at 1300 with FastOutSlowInEasing
                1f at 3500
            },
            repeatMode = RepeatMode.Restart,
        ),
        label = "buttonShine",
    )
    return Day7PromoAnim(
        celebrationDrift = drift,
        celebrationDriftPx = sinFloat(drift * TwoPi) * 6f,
        sparkleTwinkle = twinkle,
        fireworkBurst = firework,
        chestBobPx = bob * 6f,
        chestTilt = sinFloat(drift * TwoPi) * 1.2f,
        day7Pulse = pulse,
        underlineGlide = underline,
        buttonShine = buttonShine,
    )
}

private fun DrawScope.drawPromoSkyFirework(
    spec: PromoFireworkSpec,
    progress: Float,
    alpha: Float,
) {
    val burstCenter = Offset(size.width * spec.x, size.height * spec.y)
    val launchStart = Offset(size.width * (spec.x - 0.04f), size.height * (spec.y + 0.34f))
    val rocketEnd = 0.24f
    val radius = spec.radius.dp.toPx()

    if (progress < rocketEnd) {
        val launch = easeOutCubic(progress / rocketEnd)
        val rocket = Offset(
            x = launchStart.x + (burstCenter.x - launchStart.x) * launch,
            y = launchStart.y + (burstCenter.y - launchStart.y) * launch,
        )
        val tail = Offset(
            x = rocket.x - 8.dp.toPx() * (1f - launch),
            y = rocket.y + 34.dp.toPx() * (1f - launch * 0.4f),
        )
        drawLine(
            color = spec.color,
            start = tail,
            end = rocket,
            strokeWidth = 2.8.dp.toPx(),
            cap = StrokeCap.Round,
            alpha = alpha * (0.22f + 0.58f * launch),
        )
        drawCircle(
            color = Color.White,
            radius = 3.2.dp.toPx(),
            center = rocket,
            alpha = alpha * (0.56f + 0.34f * launch),
        )
        return
    }

    val burstProgress = ((progress - rocketEnd) / (1f - rocketEnd)).coerceIn(0f, 1f)
    val spread = easeOutCubic((burstProgress / 0.58f).coerceIn(0f, 1f))
    val fade = (1f - burstProgress).coerceIn(0f, 1f)
    val pop = if (burstProgress < 0.12f) burstProgress / 0.12f else 1f
    val particleAlpha = alpha * fade * pop * 0.72f

    if (burstProgress < 0.18f) {
        drawCircle(
            color = Color.White,
            radius = radius * (0.12f + burstProgress * 0.46f),
            center = burstCenter,
            alpha = alpha * (1f - burstProgress / 0.18f) * 0.34f,
        )
    }

    repeat(14) { index ->
        val angle = -PI.toFloat() * 0.92f + (PI.toFloat() * 1.84f * index / 13f)
        val distance = radius * (0.18f + 0.92f * spread)
        val gravity = radius * 1.18f * burstProgress * burstProgress
        val wind = sinFloat((burstProgress + index * 0.13f) * TwoPi) * radius * 0.08f
        val point = Offset(
            x = burstCenter.x + cosFloat(angle) * distance + wind,
            y = burstCenter.y + sinFloat(angle) * distance + gravity,
        )
        val trail = Offset(
            x = burstCenter.x + cosFloat(angle) * distance * 0.76f + wind * 0.7f,
            y = burstCenter.y + sinFloat(angle) * distance * 0.76f + gravity * 0.72f,
        )
        drawLine(
            color = if (index % 3 == 0) Color.White else spec.color,
            start = trail,
            end = point,
            strokeWidth = 1.8.dp.toPx(),
            cap = StrokeCap.Round,
            alpha = particleAlpha,
        )
        drawCircle(
            color = spec.color,
            radius = (1.8f + index % 3).dp.toPx(),
            center = point,
            alpha = particleAlpha * 0.84f,
        )
    }
}

private fun DrawScope.drawPromoStar(
    center: Offset,
    radius: Float,
    color: Color,
    alpha: Float,
) {
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        cubicTo(
            center.x + radius * 0.22f,
            center.y - radius * 0.22f,
            center.x + radius * 0.22f,
            center.y - radius * 0.22f,
            center.x + radius,
            center.y,
        )
        cubicTo(
            center.x + radius * 0.22f,
            center.y + radius * 0.22f,
            center.x + radius * 0.22f,
            center.y + radius * 0.22f,
            center.x,
            center.y + radius,
        )
        cubicTo(
            center.x - radius * 0.22f,
            center.y + radius * 0.22f,
            center.x - radius * 0.22f,
            center.y + radius * 0.22f,
            center.x - radius,
            center.y,
        )
        cubicTo(
            center.x - radius * 0.22f,
            center.y - radius * 0.22f,
            center.x - radius * 0.22f,
            center.y - radius * 0.22f,
            center.x,
            center.y - radius,
        )
        close()
    }
    drawCircle(color = color, radius = radius * 0.62f, center = center, alpha = alpha * 0.24f)
    drawPath(path = path, color = color, alpha = alpha)
}

private fun wrappedProgress(value: Float): Float {
    val raw = value % 1f
    return if (raw < 0f) raw + 1f else raw
}

private fun easeOutCubic(value: Float): Float {
    val inverted = 1f - value.coerceIn(0f, 1f)
    return 1f - inverted * inverted * inverted
}

private fun burstAlpha(value: Float): Float {
    val progress = value.coerceIn(0f, 1f)
    return when {
        progress < 0.18f -> progress / 0.18f
        progress > 0.72f -> ((1f - progress) / 0.28f).coerceIn(0f, 1f)
        else -> 1f
    }
}

private fun sinFloat(value: Float): Float = sin(value.toDouble()).toFloat()

private fun cosFloat(value: Float): Float = cos(value.toDouble()).toFloat()

@Composable
private fun EnableDialogBlurBehind(radius: Int) {
    val view = LocalView.current
    DisposableEffect(view, radius) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = radius }
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = 0 }
            }
        }
    }
}

/* ----------------------------- 转盘框（入场 / 跑灯） ----------------------------- */

@Composable
private fun LotteryBoardDialog(controller: LotteryController, source: String, onClose: () -> Unit) {
    val spinning = controller.phase == LotteryPhase.Spinning
    // 入场态（未点 Start）允许返回键关闭整条流程；跑灯进行中锁死，避免中途打断抽奖。
    Dialog(
        onDismissRequest = { if (!spinning) onClose() },
        properties = if (spinning) NonDismissible else BoardDismissible,
    ) {
        LocalizedDialogContent {
            val currency = LocalCurrencyController.current
            // 副标题「Draw up to $200…」中的金额取奖池里最大现金奖（即 grand $200）。
            val headline = controller.config.prizes
                .filter { it.type == LotteryPrizeType.CASH }
                .maxByOrNull { it.amount }

            LotteryCard {
                Text(
                    text = stringResource(R.string.lottery_title),
                    color = ReelPerksRewardPurple,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(
                        R.string.lottery_subtitle,
                        headline?.let { currency.formatLotteryAmount(it.prices, it.amount) } ?: "",
                    ),
                    color = CellLabel,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                )
                Spacer(Modifier.height(16.dp))
                LotteryGrid(controller = controller, source = source, spinning = spinning)
            }
        }
    }
}

/**
 * 3x3 转盘：中心是 Start 按钮，外圈 8 格按顺时针顺序（0..7）排布，与 [LotteryController] 的跑灯一致：
 * ```
 * 0 1 2
 * 7 ⊙ 3
 * 6 5 4
 * ```
 */
@Composable
private fun LotteryGrid(controller: LotteryController, source: String, spinning: Boolean) {
    // 每行的外圈下标；-1 = 中心 Start 按钮。
    val layout = listOf(
        listOf(0, 1, 2),
        listOf(7, -1, 3),
        listOf(6, 5, 4),
    )
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        layout.forEach { rowIndices ->
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                rowIndices.forEach { ring ->
                    if (ring < 0) {
                        StartCell(
                            spinning = spinning,
                            modifier = Modifier.weight(1f),
                            onClick = { controller.start(source) },
                        )
                    } else {
                        val prize = controller.board.getOrNull(ring)
                        PrizeCell(
                            prize = prize,
                            highlighted = controller.highlight == ring,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrizeCell(prize: LotteryPrize?, highlighted: Boolean, modifier: Modifier = Modifier) {
    val currency = LocalCurrencyController.current
    val isNone = prize?.type == LotteryPrizeType.NONE
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) CellActiveBg else CellBg)
            .then(
                // 跑灯高亮使用签到主题的紫色描边，动画位置仍由控制器决定。
                if (highlighted) Modifier.border(2.dp, ReelPerksRewardPurple, RoundedCornerShape(12.dp)) else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Image(
                painter = painterResource(
                    if (isNone) R.mipmap.lottery_no_price else R.mipmap.ic_reward_money
                ),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                contentScale = ContentScale.Fit,
            )
            FittedAmountText(
                text = if (isNone || prize == null) {
                    stringResource(R.string.lottery_cell_no_price)
                } else {
                    stringResource(
                        R.string.lottery_cell_tier,
                        currency.formatLotteryAmount(prize.prices, prize.amount),
                    )
                },
                color = if (highlighted) ReelPerksRewardPurple else CellLabel,
                fontSize = 13.sp,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun StartCell(spinning: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(ReelPerksRewardPurple.copy(alpha = if (spinning) 0.75f else 1f))
            // 跑灯进行中拦截点击，避免重复触发（控制器侧也有 running 兜底）。
            .then(if (spinning) Modifier else Modifier.noRippleClickable(onClick = onClick)),
        contentAlignment = Alignment.Center,
    ) {
        FittedAmountText(
            text = stringResource(if (spinning) R.string.lottery_drawing else R.string.lottery_start),
            color = Color.White,
            fontSize = if (spinning) 14.sp else 18.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }
}

/* ----------------------------- 结果框：中奖 ----------------------------- */

@Composable
private fun LotteryWinDialog(prize: LotteryPrize?, onGotIt: () -> Unit) {
    Dialog(onDismissRequest = {}, properties = NonDismissible) {
        LocalizedDialogContent {
            val currency = LocalCurrencyController.current
            LotteryCard {
                Text(
                    text = stringResource(R.string.lottery_win_title),
                    color = ReelPerksRewardPurple,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                // 钞票堆 + 两侧闪光（对齐设计稿 1845-161）。
                Box(contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(R.drawable.ic_money_sparkle),
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 24.dp)
                            .size(16.dp),
                    )
                    Image(
                        painter = painterResource(R.mipmap.ic_reward_money),
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Image(
                        painter = painterResource(R.drawable.ic_money_sparkle),
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 24.dp)
                            .size(20.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = prize?.let {
                        stringResource(
                            R.string.lottery_cell_tier,
                            currency.formatLotteryAmount(it.prices, it.amount),
                        )
                    } ?: "",
                    color = ResultPrizeText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                GotItButton(onClick = onGotIt)
            }
        }
    }
}

/* ----------------------------- 结果框：未中奖 ----------------------------- */

@Composable
private fun LotteryLoseDialog(onGotIt: () -> Unit) {
    Dialog(onDismissRequest = {}, properties = NonDismissible) {
        LocalizedDialogContent {
            LotteryCard {
                Text(
                    text = stringResource(R.string.lottery_lose_title),
                    color = ResultPrizeText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                Image(
                    painter = painterResource(R.mipmap.lottery_no_price),
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.lottery_lose_subtitle),
                    color = CellLabel,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                GotItButton(onClick = onGotIt)
            }
        }
    }
}

/* ----------------------------- 共用脚手架 ----------------------------- */

/** 入场、跑灯和结果复用签到奖励的浅紫到白渐变卡片，内容超出窗口时可滚动。 */
@Composable
private fun LotteryCard(content: @Composable () -> Unit) {
    DialogScaffold {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = CardTopInset)
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.verticalGradient(0f to ReelPerksRewardCardTint, 0.6f to Color.White))
                .border(1.dp, ReelPerksRewardCardTint, RoundedCornerShape(16.dp))
                .padding(horizontal = 20.dp)
                .padding(top = CardContentTopInset, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            content()
        }
        ChestHeader(modifier = Modifier.align(Alignment.TopCenter))
    }
}

/**
 * 弹框内统一定位脚手架：占满弹框窗口、内容**靠上**（顶部留 [DialogTopInset]）并水平居中。
 * 因 [NonDismissible] 用了 usePlatformDefaultWidth=false，窗口铺满，这里据此把卡片整体上移。
 */
@Composable
private fun DialogScaffold(content: @Composable BoxScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = DialogMargin)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(Modifier.height(DialogTopInset))
        Box(
            modifier = Modifier.widthIn(max = PromoPanelMaxWidth).fillMaxWidth().align(Alignment.CenterHorizontally),
            contentAlignment = Alignment.TopCenter,
            content = content,
        )
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * 宝箱 + 阳光放射光芒 + 飞舞钞票，整体带动效悬在卡片上沿（对齐设计稿 1902-6）：
 *  - 阳光：放射状光芒图（[lottery_light]）缓慢自转 + 呼吸缩放/透明度起伏（背后「阳光」光影）；
 *  - 钞票：宝箱两侧 / 底部几叠钞票（复用 [ic_reward_money]）轻微上下浮动 + 错相摆动（金钱动效）；
 *  - 闪光：两颗 [ic_money_sparkle] 错相闪烁 + 自转点缀；
 *  - 宝箱：轻微上下浮动 + 呼吸缩放，悬在最上。
 * 卡片以 [CardTopInset] 下沉、内容以 [CardContentTopInset] 让出宝箱下沿。
 */
@Composable
private fun ChestHeader(modifier: Modifier = Modifier) {
    val anim = rememberChestAnim()
    Box(
        modifier = modifier.size(GlowSize),
        contentAlignment = Alignment.Center,
    ) {
        // 阳光：放射光芒缓慢自转 + 呼吸，铺在最底、超出方框不裁剪。
        Image(
            painter = painterResource(R.mipmap.lottery_light),
            contentDescription = null,
            modifier = Modifier
                .size(LightSize)
                .graphicsLayer {
                    rotationZ = anim.lightRotation
                    scaleX = anim.lightScale
                    scaleY = anim.lightScale
                    alpha = anim.lightAlpha
                },
            contentScale = ContentScale.Fit,
        )
        // 提现档位抽取及结果共用 Figma 2:3239 的现金宝箱，沿用浮动与呼吸动画。
        Image(
            painter = painterResource(R.drawable.reward_exchange_cash_chest),
            contentDescription = null,
            modifier = Modifier
                .size(ChestSize)
                .graphicsLayer {
                    translationY = anim.chestBobPx
                    scaleX = anim.chestScale
                    scaleY = anim.chestScale
                },
            contentScale = ContentScale.Fit,
        )
        // 飞舞钞票：宝箱左下 / 右下 / 左上各一叠，错相浮动 + 轻微摆动，叠在宝箱前。
        FloatingMoney(
            bobPx = anim.moneyBobA,
            rotation = anim.moneySwayA,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = (-56).dp, y = 30.dp)
                .size(34.dp),
        )
        FloatingMoney(
            bobPx = anim.moneyBobB,
            rotation = anim.moneySwayB,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = 54.dp, y = 26.dp)
                .size(30.dp),
        )
        FloatingMoney(
            bobPx = anim.moneyBobB,
            rotation = anim.moneySwayA,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = (-52).dp, y = (-24).dp)
                .size(22.dp),
        )
        // 闪光点缀：左下 / 右上各一颗。
        LotterySparkle(
            state = anim.leftSparkle,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 14.dp, y = 22.dp)
                .size(16.dp),
        )
        LotterySparkle(
            state = anim.rightSparkle,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-18).dp, y = 36.dp)
                .size(20.dp),
        )
    }
}

/** 一叠飞舞的钞票（浮动 + 轻微摆动）。 */
@Composable
private fun FloatingMoney(bobPx: Float, rotation: Float, modifier: Modifier) {
    Image(
        painter = painterResource(R.mipmap.ic_reward_money),
        contentDescription = null,
        modifier = modifier.graphicsLayer {
            translationY = bobPx
            rotationZ = rotation
        },
        contentScale = ContentScale.Fit,
    )
}

/** 单颗钞票闪光（缩放 / 透明度 / 自转）。 */
@Composable
private fun LotterySparkle(state: LotterySparkleState, modifier: Modifier) {
    Image(
        painter = painterResource(R.drawable.ic_money_sparkle),
        contentDescription = null,
        modifier = modifier.graphicsLayer {
            scaleX = state.scale
            scaleY = state.scale
            alpha = state.alpha
            rotationZ = state.rotation
        },
    )
}

/** 某一帧的闪光变换。 */
private data class LotterySparkleState(val scale: Float, val alpha: Float, val rotation: Float)

/** 某一帧的宝箱头部整体动效。 */
private data class ChestAnim(
    val lightRotation: Float,
    val lightScale: Float,
    val lightAlpha: Float,
    val chestBobPx: Float,
    val chestScale: Float,
    val moneyBobA: Float,
    val moneyBobB: Float,
    val moneySwayA: Float,
    val moneySwayB: Float,
    val leftSparkle: LotterySparkleState,
    val rightSparkle: LotterySparkleState,
)

/** 闪烁关键帧：周期内先快速亮起（[flashAt] 达峰）再回落到暗、保持到周期结束，形成「闪一下→歇一拍」。 */
private fun lotteryTwinkleKeyframes(period: Int, flashAt: Int, dimAt: Int) = keyframes<Float> {
    durationMillis = period
    0f at 0
    1f at flashAt using FastOutSlowInEasing
    0f at dimAt using FastOutSlowInEasing
    0f at period
}

/** 闪烁相位 → 闪光变换（缩放 0.7→1.2、透明度 0.4→1，自转角单独传入）。 */
private fun lotterySparkleState(twinkle: Float, rotation: Float) = LotterySparkleState(
    scale = 0.7f + 0.5f * twinkle,
    alpha = 0.4f + 0.6f * twinkle,
    rotation = rotation,
)

/** 驱动宝箱头部循环动效（阳光自转+呼吸、宝箱浮动、钞票错相浮动摆动、两颗闪光错相闪烁+自转）。 */
@Composable
private fun rememberChestAnim(): ChestAnim {
    val transition = rememberInfiniteTransition(label = "lotteryChest")
    val breathe by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe",
    )
    val bob by transition.animateFloat(
        initialValue = 1f, targetValue = -1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bob",
    )
    // 钞票两组错相浮动（周期 / 相位错开）。
    val moneyA by transition.animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "moneyA",
    )
    val moneyB by transition.animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
            initialStartOffset = StartOffset(600),
        ),
        label = "moneyB",
    )
    val twinkleLeft by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(lotteryTwinkleKeyframes(period = 1700, flashAt = 480, dimAt = 1150)),
        label = "twinkleLeft",
    )
    val twinkleRight by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = lotteryTwinkleKeyframes(period = 2200, flashAt = 620, dimAt = 1450),
            initialStartOffset = StartOffset(850),
        ),
        label = "twinkleRight",
    )
    val spin by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(8000, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    )
    // 阳光缓慢自转（一圈 24s，营造「阳光」流动感）。
    val sunSpin by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "sunSpin",
    )
    return ChestAnim(
        lightRotation = sunSpin,
        lightScale = 0.94f + 0.1f * breathe,
        lightAlpha = 0.75f + 0.25f * breathe,
        chestBobPx = bob * 4f,
        chestScale = 1f + 0.03f * breathe,
        moneyBobA = moneyA * 5f,
        moneyBobB = moneyB * 5f,
        moneySwayA = moneyA * 8f,
        moneySwayB = -moneyB * 8f,
        leftSparkle = lotterySparkleState(twinkle = twinkleLeft, rotation = spin),
        rightSparkle = lotterySparkleState(twinkle = twinkleRight, rotation = -spin),
    )
}

@Composable
private fun GotItButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    WalletDialogAction(
        text = stringResource(R.string.tasks_check_in_got_it),
        onClick = onClick,
        busy = false,
        modifier = modifier,
    )
}

/**
 * Day7 宣传框专属 CTA：在共用的 [GotItButton] 之外，额外加了按压回弹 + 周期性 sheen 扫光，
 * 不影响中奖 / 未中奖框（它们仍用 [GotItButton]）。[shine] 由主动画的 buttonShine 驱动。
 */
@Composable
private fun Day7PromoCtaButton(onClick: () -> Unit, shine: Float, modifier: Modifier = Modifier) {
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(durationMillis = if (pressed) 90 else 220, easing = FastOutSlowInEasing),
        label = "day7CtaPress",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(10.dp))
            .background(ReelPerksRewardPurple)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { onClick() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        // 周期性扫光：一道斜向白色高光横扫过按钮（shine 1→0 重启时停在右侧外，无可见跳变）。
        BoxWithConstraints(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(10.dp)),
        ) {
            val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(46.dp)
                    .graphicsLayer {
                        translationX = widthPx * (-0.35f + 1.7f * shine)
                        rotationZ = 18f
                    }
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.32f), Color.Transparent)
                        )
                    )
            )
        }
        Text(
            text = stringResource(R.string.tasks_check_in_got_it),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * 在弹框内重新提供「按 App 语言本地化」的 Context / Configuration（[Dialog] 新建窗口后内部
 * stringResource 默认回退设备语言，这里纠正，同 RewardDialog / WithdrawDialogs）。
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

/**
 * 抽奖格 / 结果奖品的金额展示：有区域固定价（[prices]）时按当前地区取 br / us 直接展示、不走汇率
 * 换算（与提现页 formatTierAmount 同口径）；为 null 时回退按基准 [base] 紧凑换算。
 */
private fun CurrencyController.formatLotteryAmount(prices: RegionPrices?, base: Double): String =
    formatRegionalAmount(prices, base)

/* 宝箱悬浮尺寸：光晕方框 [GlowSize] 内居中宝箱 [ChestSize]；卡片下沉 [CardTopInset]、内容让出
   [CardContentTopInset] 使标题落在宝箱下沿之下、不被宝箱压住（几何：宝箱下沿 ≈ GlowSize/2 + ChestSize/2）。
   [DialogTopInset] 控制整张卡在弹框窗口内的上移量（越小越靠上）。 */
private val ChestSize = 96.dp
private val GlowSize = 200.dp
private val LightSize = 230.dp
private val CardTopInset = 104.dp
private val CardContentTopInset = 50.dp
private val DialogTopInset = 72.dp
