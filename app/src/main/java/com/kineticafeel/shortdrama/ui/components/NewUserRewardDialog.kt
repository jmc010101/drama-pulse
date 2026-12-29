package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.data.CurrencyController
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.BadgePink
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardCardTint
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min

// ReelPerks V1.0.1 新人奖励弹窗（387:1705、387:1741）。
private val CardWidth = 315.dp
private val CardHeight = 307.dp
private val CompactCardHeight = 237.dp
private val HeaderHeight = 85.dp
private val LightWidth = 239.dp
private val LightHeight = 85.dp
private val RibbonWidth = 162.dp
private val RibbonHeight = 64.dp
private val BannerHeight = 137.dp
private val CouponHeight = 139.dp
private val MoneyWidth = 50.8.dp
private val MoneyHeight = 41.55.dp
private val VipOffsetY = 174.dp
private val ButtonOffsetY = 241.dp
private val CompactButtonOffsetY = 171.dp
private val ButtonHeight = 46.dp

private val VipDark = Color(0xFF333333)
private val HintGray = Color(0xFF999999)

/** 弹框内文案。Dialog 新建窗口内 stringResource 会回退设备语言，故全部由调用方解析好传入。 */
@Immutable
data class NewUserRewardTexts(
    val title: String,          // 「Welcome Bonus」
    val vipLine: String,        // 「VIP privilege · no limit」
    val showEpisodeHint: Boolean,
    val episodeHint: String,    // 「Every 5 episodes, cash out $0.10」（已带金额的完整句）
    val episodeAmount: String,  // [episodeHint] 中需要标红的金额子串
    val claim: String,          // 「Claim now」
    val closeDescription: String, // 关闭按钮无障碍文案
)

/**
 * 新人奖励弹框：紫色蝴蝶结 + 淡紫渐变卡片 +
 * 优惠券金币横幅、金币插画和领取按钮。特殊提现市场显示生效的权益说明。
 *
 * 右上角关闭只收起本次弹框，保留待领取金额；领取后回调 [onClaim]，并带出金额文本在屏幕中的
 * bounds，供 [NewUserRewardFlightOverlay] 从原位起飞、飞向首页右上角余额胶囊。
 *
 * 文案见 [NewUserRewardTexts]。金币数由 [formatAmount] 按应用语言格式化。
 */
@Composable
fun NewUserRewardDialog(
    amount: Double,
    texts: NewUserRewardTexts,
    formatAmount: (Double) -> String,
    onClaim: (amountBounds: Rect?) -> Unit,
    onDismiss: () -> Unit,
) {
    // 入场（弹性放大 + 淡入）与金额滚动/回弹，节奏与全 App 奖励弹框一致。
    val appearScale = remember { Animatable(0.84f) }
    val appearAlpha = remember { Animatable(0f) }
    val count = remember { Animatable(0f) }
    val punch = remember { Animatable(1f) }
    LaunchedEffect(amount) {
        launch { appearScale.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)) }
        launch { appearAlpha.animateTo(1f, tween(durationMillis = 180)) }
        count.animateTo(amount.toFloat(), tween(durationMillis = 800, delayMillis = 250, easing = FastOutSlowInEasing))
        punch.animateTo(1.14f, tween(durationMillis = 110, easing = FastOutSlowInEasing))
        punch.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
    }

    // 关闭序列：先播放缩小淡出，再按点击目标决定领取或仅收起弹框。
    var exitAction by remember { mutableStateOf<ExitAction?>(null) }
    val exit = remember { Animatable(1f) }
    var amountBounds by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(exitAction) {
        val action = exitAction ?: return@LaunchedEffect
        exit.animateTo(0f, tween(durationMillis = 150, easing = FastOutSlowInEasing))
        when (action) {
            ExitAction.CLAIM -> onClaim(amountBounds)
            ExitAction.DISMISS -> onDismiss()
        }
    }

    // 防「幽灵点击」：开屏广告等第三方 Activity 覆盖本页时可能注入穿透点击（实测会精准落在按钮位上）。
    // 仅当宿主 Activity 处于 RESUMED（用户真正看得到弹框）且入场动画播完后，领取按钮才响应。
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
        delay(500)
        interactive = true
    }

    val isWhole = amount % 1.0 == 0.0
    val rollingValue = if (isWhole) count.value.toLong().toDouble() else count.value.toDouble()
    val cardHeight = if (texts.showEpisodeHint) CardHeight else CompactCardHeight
    val buttonOffsetY = if (texts.showEpisodeHint) ButtonOffsetY else CompactButtonOffsetY

    Dialog(
        // Figma 只提供显式关闭入口；返回键和点外部不关闭。
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.7f * appearAlpha.value * exit.value)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(max = CardWidth).fillMaxWidth()
                    .height(HeaderHeight + cardHeight)
                    .offset(y = (-54).dp)
                    // Center the complete stack; all child coordinates use its top-left origin.
                    .graphicsLayer {
                        val s = appearScale.value * (0.92f + 0.08f * exit.value)
                        scaleX = s
                        scaleY = s
                        alpha = appearAlpha.value * exit.value
                    },
                contentAlignment = Alignment.TopStart,
            ) {
                // 原始光效图片的透明通道按 Figma 53% 透明度绘制，不改变它的颜色与光束形状。
                Image(
                    painter = painterResource(R.drawable.new_user_reward_light),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .size(LightWidth, LightHeight)
                        .graphicsLayer { alpha = 0.53f },
                )

                // 卡片：淡紫 → 白竖向渐变。
                Box(
                    modifier = Modifier
                        .padding(top = HeaderHeight)
                        .fillMaxWidth().height(cardHeight)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.verticalGradient(
                                0f to ReelPerksRewardCardTint,
                                0.526f to Color.White,
                                1f to Color.White,
                            ),
                        ),
                    contentAlignment = Alignment.TopStart,
                ) {
                    Text(
                        text = texts.title,
                        color = ReelPerksRewardPurple,
                        fontSize = 18.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.TopCenter).offset(y = 22.dp)
                            .padding(horizontal = 32.dp).fillMaxWidth(),
                    )

                    // 紫色优惠券底形来自 Figma 矢量图层，保留原始 275 × 137 尺寸。
                    Image(
                        painter = painterResource(R.drawable.new_user_reward_banner),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .offset(y = 57.dp).padding(horizontal = 20.dp)
                            .fillMaxWidth().height(BannerHeight),
                    )

                    // 白色票券区域与顶部凹口来自同一份 Figma 矢量资源。
                    Image(
                        painter = painterResource(R.drawable.new_user_reward_coupon),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .offset(y = 141.dp)
                            .fillMaxWidth().height(CouponHeight),
                    )

                    BoxWithConstraints(
                        modifier = Modifier.offset(y = 82.dp).padding(horizontal = 32.dp).fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val formatted = formatAmount(rollingValue)
                        val measurer = rememberTextMeasurer()
                        val style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold)
                        val width = measurer.measure(formatted, style = style, softWrap = false).size.width
                        val reserved = with(LocalDensity.current) { 44.dp.roundToPx() }
                        // 为金币图标和金额回弹预留宽度，保留完整金额。
                        val fit = ((constraints.maxWidth / 1.14f - reserved) / width.coerceAtLeast(1))
                            .coerceIn(0.1f, 1f)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .onGloballyPositioned { amountBounds = it.boundsInRoot() }
                                .graphicsLayer {
                                    scaleX = punch.value
                                    scaleY = punch.value
                                },
                        ) {
                            RewardCoinIcon(Modifier.size(22.dp))
                            Text("+", color = Color.White, fontSize = 18.sp)
                            Text(
                                text = formatted,
                                color = Color.White,
                                style = style.copy(fontSize = 32.sp * fit),
                                lineHeight = 38.sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    if (texts.showEpisodeHint) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.offset(y = VipOffsetY).padding(horizontal = 20.dp).fillMaxWidth(),
                        ) {
                            Text(
                                text = texts.vipLine,
                                color = VipDark,
                                fontSize = 14.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = rememberEpisodeHint(texts),
                                color = HintGray,
                                fontSize = 13.sp,
                                lineHeight = 16.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // 领取按钮：Figma 纯紫 10dp 圆角。
                    Box(
                        modifier = Modifier
                            .offset(y = buttonOffsetY)
                            .padding(horizontal = 20.dp).fillMaxWidth().height(ButtonHeight)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ReelPerksRewardPurple)
                            .noRippleClickable {
                                if (interactive && resumed && exitAction == null) {
                                    exitAction = ExitAction.CLAIM
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = texts.claim,
                            color = Color.White,
                            fontSize = 16.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Image(
                    painter = painterResource(R.drawable.new_user_reward_floating_coins),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.offset(y = 54.dp).padding(start = 10.dp, end = 19.dp)
                        .fillMaxWidth().height(68.dp),
                )

                Image(
                    painter = painterResource(R.drawable.new_user_reward_ribbon),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .align(Alignment.TopCenter).offset(y = 31.dp)
                        .size(RibbonWidth, RibbonHeight),
                )

                Image(
                    painter = painterResource(R.drawable.new_user_reward_star_large),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = 65.dp, y = 31.dp)
                        .size(15.dp),
                )
                Image(
                    painter = painterResource(R.drawable.new_user_reward_star_small),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-65).dp, y = 68.dp)
                        .size(11.dp),
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 12.dp, y = (-5).dp)
                        .size(48.dp)
                        .noRippleClickable {
                            if (interactive && resumed && exitAction == null) {
                                exitAction = ExitAction.DISMISS
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.new_user_reward_close),
                        contentDescription = texts.closeDescription,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

private enum class ExitAction { CLAIM, DISMISS }

/** 「每看 N 集可提现 X」句中金额子串标红。 */
@Composable
private fun rememberEpisodeHint(texts: NewUserRewardTexts): AnnotatedString =
    remember(texts.episodeHint, texts.episodeAmount) {
        buildAnnotatedString {
            val i = texts.episodeHint.indexOf(texts.episodeAmount)
            if (i < 0 || texts.episodeAmount.isEmpty()) {
                append(texts.episodeHint)
            } else {
                append(texts.episodeHint.substring(0, i))
                withStyle(SpanStyle(color = BadgePink)) { append(texts.episodeAmount) }
                append(texts.episodeHint.substring(i + texts.episodeAmount.length))
            }
        }
    }

/**
 * 解析新人奖励弹框文案。须在「已应用 App 语言」的作用域内调用（如 MainScreen），
 * 不能在 Dialog 内容里（Dialog 新窗口的 stringResource 会回退设备语言）。
 *
 * 「每看 N 集提现 X」沿用生效的最低观看门槛档位。对应档位不可用时收起该提示。
 */
@Composable
fun rememberNewUserRewardTexts(showEpisodeHint: Boolean): NewUserRewardTexts {
    val context = LocalContext.current.applicationContext
    val appLanguage = LocalAppLanguage.current
    val currency = LocalCurrencyController.current
    val config by remember(context, appLanguage) {
        WithdrawConfigManager.configFlow(context, appLanguage)
    }.collectAsState(initial = WithdrawConfigManager.load(context, appLanguage))
    val tiers = config.tiers
    val episodeTier = remember(tiers) { tiers.firstOrNull { it.isSpecial && it.threshold.watch > 0 } }
    val episodeAmount = episodeTier?.priceText(currency).orEmpty()
    val episodeHint = if (showEpisodeHint && episodeTier != null) {
        stringResource(R.string.new_user_reward_episode_hint, episodeTier.threshold.watch, episodeAmount)
    } else ""
    return NewUserRewardTexts(
        title = stringResource(R.string.new_user_reward_title),
        vipLine = if (showEpisodeHint && episodeTier != null) stringResource(R.string.new_user_reward_vip_line) else "",
        showEpisodeHint = episodeHint.isNotEmpty(),
        episodeHint = episodeHint,
        episodeAmount = episodeAmount,
        claim = stringResource(R.string.new_user_reward_claim),
        closeDescription = stringResource(R.string.cd_close),
    )
}

/**
 * 档位金额展示：有区域固定价时按当前地区取 br / us 值原样展示，否则按基准金额紧凑格式（与提现页同规则）。
 * 首页首次引导气泡（ui/guide）展示特殊档金额时复用同一口径。
 */
internal fun WithdrawTier.priceText(currency: CurrencyController): String = currency.formatTierAmount(this)

/**
 * 新人奖励「金额飞向余额」联动动画（弹框关闭后由 MainScreen 顶层渲染）：
 * 金币从弹框金额原位（[startBounds]）沿贝塞尔弧线飞向首页金币余额
 * （[LocalBalanceBadgeAnchor]；不可用时飞屏幕右上角兜底），全程缩小至余额胶囊字号比例。
 *
 * 入账完成后才播放动画，动画结束后回调 [onFinished]。
 */
@Composable
fun NewUserRewardFlightOverlay(
    amount: Double,
    startBounds: Rect?,
    formatAmount: (Double) -> String,
    onFinished: () -> Unit,
) {
    val anchor = LocalBalanceBadgeAnchor.current
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.getTop(density)

    val progress = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = 620, easing = FastOutSlowInEasing))
        fade.animateTo(0f, tween(durationMillis = 160))
        onFinished()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        // 起点：弹框金额原位；落点：余额胶囊中心（锚点缺失时飞屏幕右上角兜底）。
        val start = startBounds?.center ?: Offset(widthPx / 2f, heightPx * 0.42f)
        val target = anchor?.bounds?.center ?: Offset(
            widthPx - with(density) { 56.dp.toPx() },
            statusBarTop + with(density) { 44.dp.toPx() },
        )
        // 贝塞尔控制点：中点向上外侧抬起，让轨迹先扬起再俯冲进胶囊。
        val control = Offset(
            (start.x + target.x) / 2f - widthPx * 0.12f,
            min(start.y, target.y) - heightPx * 0.10f,
        )

        fun pointAt(t: Float): Offset {
            val u = 1f - t
            return Offset(
                u * u * start.x + 2f * u * t * control.x + t * t * target.x,
                u * u * start.y + 2f * u * t * control.y + t * t * target.y,
            )
        }

        // 金币边飞边转，临近落点先行淡出。
        RewardCoinIcon(
            modifier = Modifier
                .size(MoneyWidth, MoneyHeight)
                .graphicsLayer {
                    val t = ((progress.value - 0.08f) / 0.92f).coerceIn(0f, 1f)
                    val p = pointAt(t)
                    translationX = p.x - size.width / 2f
                    translationY = p.y - size.height / 2f
                    val s = lerp(0.9f, 0.35f, t)
                    scaleX = s
                    scaleY = s
                    rotationZ = -10f + t * 50f
                    alpha = fade.value * (1f - ((t - 0.72f).coerceAtLeast(0f) / 0.28f))
                },
        )
        // 飞行的金额文本：从弹框字号缩到余额胶囊字号比例。
        Text(
            text = formatAmount(amount),
            color = Color.White,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            style = TextStyle(
                shadow = Shadow(color = Color(0x66000000), offset = Offset(0f, 2f), blurRadius = 8f),
            ),
            modifier = Modifier.graphicsLayer {
                val t = progress.value
                val p = pointAt(t)
                translationX = p.x - size.width / 2f
                translationY = p.y - size.height / 2f
                val s = lerp(1f, 0.42f, t)
                scaleX = s
                scaleY = s
                alpha = fade.value
            },
        )
    }
}
