package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.CheckInType
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.coinCount
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.modifier.shimmerLoop
import com.kineticafeel.shortdrama.ui.modifier.wiggleLoop
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* ----------------------------- 设计稿配色（Figma 2266:569） ----------------------------- */

private val BannerPurpleStart = Color(0xFFA676F5)
private val BannerPurpleEnd = ReelPerksRewardPurple
private val TitleDark = Color(0xFF333333)        // 标题「line1」深色小字
private val TitleGradStart = Color(0xFF927FF6)
private val TitleGradEnd = ReelPerksRewardPurple
private val TitleShadow = Color(0x263686FF)
private val ItemBg = Color(0xFFF2F2FF)
private val ItemClaimableBg = Color(0xFFEFE8FF)
private val ItemClaimableBorder = ReelPerksRewardPurple
private val DayLabelDim = Color(0xFFA1A1A1)      // 普通 Day 标签
private val DayLabelActive = Color(0xFF666666)   // 当前可签 Day 标签
private val AmountPurple = ReelPerksRewardPurple
private val SignedScrim = Color(0x66FFFFFF)      // 已签格白色半透明遮罩

/** 签到弹窗金额只展示数值，货币符号由图标/页面语境表达。 */

/* ----------------------------- 卡片几何（对齐 Figma，容器原点=关闭 X 顶部） ----------------------------- */
/*
 * Figma 帧宽 375，各元素绝对坐标换算到「以关闭 X 顶部(y=186) 为原点」的容器坐标：
 *   容器尺寸 = 白卡宽 315 × (白卡顶距 130 + 白卡高 294) = 315 × 424。
 * 层叠顺序（后绘者在上）：红 banner → 日历插画 → 白卡（不透明，盖住 banner/日历下半） →
 *   日格 → 按钮 → 标题两行 → 关闭 X → 点缀星。白卡盖住 banner 下沿，故 banner 无可见接缝。
 */
private val ContainerW = 315.dp
private val CardH = 294.dp
private val CardTop = 130.dp                 // 白卡顶在容器内的 y（316-186）
private val ContainerH = CardTop + CardH     // 424
// 白卡圆角不超过 banner 侧边内距(16dp)，否则圆角缺口会透出下方红 banner 的侧沿。
private val CardCorner = 16.dp

private val BannerW = 283.dp
private val BannerH = 109.dp
private val BannerX = 16.dp                   // 46-30
private val BannerY = 74.dp                   // 260-186（下半 [130,183] 被白卡盖住）

private val CalendarSize = 124.dp
private val CalendarX = 175.28.dp
private val CalendarY = 29.96.dp

private val TitleLine1X = 29.dp               // 59-30
private val TitleLine1Y = 84.dp               // ≈272-186
private val TitleLine2X = 35.dp               // 65-30
private val TitleLine2Y = 112.dp              // ≈299-186
private const val TitleTilt = -3.2f           // 标题整体轻微倾斜（度）

private val GridX = 16.dp                      // 46-30
private val GridY = 172.dp                     // 358-186
private val RowGap = 12.dp
private val ItemGap = 13.dp
private val ItemHeight = 77.dp
private val NarrowItemWidth = 61.dp
private val WideItemWidth = 135.dp             // Day7 宽格
private val CoinSize = 22.dp

private val ButtonX = 16.dp
private val ButtonY = 358.dp                   // 544-186
private val ButtonW = 283.dp
private val ButtonHeight = 46.dp

private val CloseSize = 32.dp
private val CloseX = ContainerW - CloseSize    // 贴容器右缘
private val CloseY = 0.dp

/**
 * 「每日签到」提醒弹框（Figma 7067:3386）。
 *
 * 紫色 banner、斜边渐变白卡与日历使用设计素材；标题仍使用两行本地化文案，
 * 奖励类型、金额及当前可签状态仍取自业务配置，不使用设计稿的静态示例数据。
 *
 * 动画：遮罩淡入 + 卡片 spring 弹入（缩放+淡入+上浮）+ 日历延迟弹出并轻微摇摆 + 按钮循环扫光 +
 *      当前可签格图标铃铛式晃动。
 *
 * @param days         7 天签到项（已按区域解析 type/amount）
 * @param claimableDay 今天点签到会命中的那一天（Day1..DayN）；用于高亮 + 图标晃动
 * @param pendingDrawDay 已签到但抽奖未真正抽过的那一天（Day2/Day7）；该日不打钩、点「Check in now」重开抽奖
 * @param onCheckIn    点「Check in now」（未签→广告后签到；抽奖日未抽→重开抽奖）
 * @param onDismiss    返回键 / 关闭 X
 */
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
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.70f * scrimAlpha.value)),
            // 整屏居中偏上（垂直 bias -0.12）：视觉重心更靠上，避免看着偏下。
            contentAlignment = BiasAlignment(0f, -0.12f),
        ) {
            Box(
                modifier = Modifier
                    .size(ContainerW, ContainerH)
                    .graphicsLayer {
                        alpha = appear.value
                        scaleX = pop.value
                        scaleY = pop.value
                        translationY = (1f - appear.value) * 28.dp.toPx()
                    },
            ) {
                // ① 红 banner（圆角顶 + 白描边），下半沉入白卡后被盖住。
                Box(
                    modifier = Modifier
                        .offset(x = BannerX, y = BannerY)
                        .size(BannerW, BannerH)
                        .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 16.dp))
                        .background(Brush.horizontalGradient(listOf(BannerPurpleStart, BannerPurpleEnd)))
                        .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(topStart = 32.dp, topEnd = 16.dp)),
                ) {
                    Image(
                        painter = painterResource(R.drawable.tasks_checkin_dots),
                        contentDescription = null,
                        modifier = Modifier.offset((-16).dp, (-22).dp).size(133.dp),
                    )
                    Image(
                        painter = painterResource(R.drawable.tasks_checkin_dots),
                        contentDescription = null,
                        modifier = Modifier.offset(122.dp, (-27).dp).size(133.dp),
                    )
                }

                // ② 日历插画：从右上探出，延迟弹出 + 轻微摇摆。
                Image(
                    painter = painterResource(R.drawable.tasks_checkin_calendar),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .offset(x = CalendarX, y = CalendarY)
                        .size(CalendarSize)
                        .graphicsLayer {
                            scaleX = calPop.value
                            scaleY = calPop.value
                            rotationZ = 9.11f + calRot.value + sway
                            transformOrigin = TransformOrigin(0.5f, 0.85f)
                        },
                )

                // ③ 白卡：不透明，盖住 banner / 日历下半，形成无缝「便签」观感。
                Image(
                    painter = painterResource(R.drawable.tasks_checkin_card),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .offset(y = CardTop)
                        .size(ContainerW, CardH),
                )
                Image(
                    painter = painterResource(R.drawable.tasks_checkin_floating_coin),
                    contentDescription = null,
                    modifier = Modifier.offset(135.dp, 56.dp).size(32.dp),
                )

                // ④ 7 天日格
                Box(modifier = Modifier.offset(x = GridX, y = GridY).width(BannerW)) {
                    DayGrid(days = days, claimableDay = claimableDay, pendingDrawDay = pendingDrawDay)
                }

                // ⑤ 主 CTA
                Box(modifier = Modifier.offset(x = ButtonX, y = ButtonY)) {
                    CheckInNowButton(onClick = onCheckIn)
                }

                // ⑥ 标题两行（本地化）：line1 深色小字，line2 渐变大字，整体轻微倾斜。
                OutlinedTitle(
                    text = stringResource(R.string.tasks_check_in_banner_line1),
                    fontSize = 24.sp,
                    fill = SolidFill(TitleDark),
                    modifier = Modifier.offset(x = TitleLine1X, y = TitleLine1Y),
                )
                OutlinedTitle(
                    text = stringResource(R.string.tasks_check_in_banner_line2),
                    fontSize = 28.sp,
                    fill = GradientFill(Brush.horizontalGradient(listOf(TitleGradStart, TitleGradEnd))),
                    modifier = Modifier.offset(x = TitleLine2X, y = TitleLine2Y),
                )

                // ⑦ 点缀小星（呼应设计里标题旁的 ✨）
                CheckInDecorations()

                // ⑧ 关闭 X：容器右上角
                Image(
                    painter = painterResource(R.drawable.tasks_checkin_close),
                    contentDescription = null,
                    modifier = Modifier
                        .offset(x = CloseX, y = CloseY)
                        .size(CloseSize)
                        .noRippleClickable(onClick = onDismiss),
                )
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

/** 标题填充方式：纯色或渐变。 */
private sealed interface TitleFill
private data class SolidFill(val color: Color) : TitleFill
private data class GradientFill(val brush: Brush) : TitleFill

/**
 * 「贴纸」风描边标题：先画白色描边（Stroke 文字），再叠彩色/渐变填充，得到设计里的白边字效果。
 * 整体带轻微倾斜 [TitleTilt] 与红色柔光投影。
 */
@Composable
private fun OutlinedTitle(
    text: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fill: TitleFill,
    modifier: Modifier = Modifier,
) {
    val outlinePx = with(LocalDensity.current) { 8.dp.toPx() }
    val shadow = Shadow(color = TitleShadow, offset = Offset(0f, 4f), blurRadius = 4f)
    Box(modifier = modifier.graphicsLayer { rotationZ = TitleTilt }) {
        // 白色描边（Stroke 只描字形轮廓，压在填充字下方 → 露出白边）
        Text(
            text = text,
            style = TextStyle(
                fontSize = fontSize,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                drawStyle = Stroke(width = outlinePx),
                shadow = shadow,
            ),
        )
        // 彩色/渐变填充
        Text(
            text = text,
            style = when (fill) {
                is SolidFill -> TextStyle(fontSize = fontSize, fontWeight = FontWeight.ExtraBold, color = fill.color, shadow = shadow)
                is GradientFill -> TextStyle(fontSize = fontSize, fontWeight = FontWeight.ExtraBold, brush = fill.brush, shadow = shadow)
            },
        )
    }
}

/** 4 尖角「闪光」点缀。 */
@Composable
private fun Sparkle(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val ro = size.minDimension / 2f
        val ri = ro * 0.34f
        val path = Path()
        for (i in 0 until 8) {
            val r = if (i % 2 == 0) ro else ri
            val a = -PI / 2 + i * (PI / 4)
            val x = cx + r * cos(a).toFloat()
            val y = cy + r * sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
    }
}

@Composable
private fun CheckInDecorations() {
    val decorations = listOf(
        R.drawable.tasks_checkin_star31 to Pair(3.dp, 76.dp),
        R.drawable.tasks_checkin_star40 to Pair(176.dp, 52.dp),
        R.drawable.tasks_checkin_star40 to Pair(303.dp, 70.dp),
        R.drawable.tasks_checkin_star41 to Pair(189.dp, 60.dp),
        R.drawable.tasks_checkin_star33 to Pair(46.dp, 230.dp),
        R.drawable.tasks_checkin_star33 to Pair(263.dp, 176.dp),
        R.drawable.tasks_checkin_star35 to Pair(89.dp, 78.dp),
        R.drawable.tasks_checkin_star36 to Pair(147.dp, 95.dp),
        R.drawable.tasks_checkin_star37 to Pair(106.dp, 136.dp),
        R.drawable.tasks_checkin_star32 to Pair(271.dp, 145.dp),
        R.drawable.tasks_checkin_star38 to Pair(106.dp, 88.dp),
        R.drawable.tasks_checkin_star38 to Pair(117.dp, 86.dp),
    )
    decorations.forEach { (asset, position) ->
        Image(
            painter = painterResource(asset),
            contentDescription = null,
            modifier = Modifier.offset(position.first, position.second).size(11.dp),
        )
    }
}

@Composable
private fun DayGrid(
    days: List<CheckInDayUiState>,
    claimableDay: Int,
    pendingDrawDay: Int?,
) {
    // 第一行 Day1–4，第二行 Day5、Day6、Day7（Day7 宽格）。按 day 取，避免依赖列表顺序。
    val byDay = days.associateBy { it.day }
    Column(verticalArrangement = Arrangement.spacedBy(RowGap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(ItemGap)) {
            (1..4).forEach { d ->
                byDay[d]?.let {
                    ReminderDayItem(state = it, claimable = d == claimableDay, suppressSigned = d == pendingDrawDay, width = NarrowItemWidth)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ItemGap)) {
            listOf(5 to NarrowItemWidth, 6 to NarrowItemWidth, 7 to WideItemWidth).forEach { (d, w) ->
                byDay[d]?.let {
                    ReminderDayItem(state = it, claimable = d == claimableDay, suppressSigned = d == pendingDrawDay, width = w)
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
    width: Dp,
) {
    val isUnlock = state.type == CheckInType.UNLOCK
    // 抽奖日「已签但未真正抽过」→ 不打钩（真正抽过才覆盖）。
    val isSigned = state.status == CheckInStatus.SIGNED && !suppressSigned
    val bg = if (claimable) ItemClaimableBg else ItemBg
    val dayColor = if (claimable) DayLabelActive else DayLabelDim

    Box(
        modifier = Modifier
            .width(width)
            .height(ItemHeight)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .then(
                if (claimable) Modifier.border(1.dp, ItemClaimableBorder, RoundedCornerShape(12.dp)) else Modifier
            ),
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
                        if (isUnlock) R.drawable.tasks_gift else R.drawable.reward_coin_stack
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(CoinSize)
                        .wiggleLoop(active = claimable),
                )
                FittedAmountText(
                    text = coinCount(state.amount, LocalAppLanguage.current.contentTag),
                    color = AmountPurple,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.width(width).padding(horizontal = 4.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }

        // 已签到（连续签到里今天之前的天数）：仅盖白色半透明遮罩弱化，不再叠打钩。
        if (isSigned) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SignedScrim),
            )
        }
    }
}

@Composable
private fun CheckInNowButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(ButtonW)
            .height(ButtonHeight)
            .clip(RoundedCornerShape(10.dp))
            // shimmer 需置于 background 之前，离屏图层才能捕获到填充做扫光。
            .shimmerLoop()
            .background(ReelPerksRewardPurple)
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
