package com.kineticafeel.shortdrama.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.ui.components.DramaCard
import kotlin.math.roundToInt

/** 高亮边框相对卡片的外扩量。 */
internal val HighlightInset = 3.dp

/** 以网格可视区为基准，返回露出完整卡片和白框所需的上移像素。0 表示可以展示，null 表示上移也无法完整展示。 */
internal fun homeGuideScrollDistance(cardTop: Int, cardHeight: Int, viewportHeight: Int, inset: Int): Int? {
    if (cardHeight <= 0 || cardTop < inset || cardHeight + 2 * inset > viewportHeight) return null
    return (cardTop + cardHeight + inset - viewportHeight).coerceAtLeast(0)
}

private val HintArrowWidth = 76.dp
private val HintArrowHeight = 34.dp
private val HintTextGap = 24.dp

/**
 * 首页列表首次引导：全屏压暗（背景模糊由 MainScreen 对主框架施加），原位复刻第一张
 * 短剧卡片并以白色圆角框高亮，白色文字展示当前提现档位进度，弯曲箭头指向卡片。
 *
 * 点击引导层任意位置都走 [onOpenCard]（关闭引导并直接开播高亮短剧）；
 * 返回键仅被消费，不允许关闭引导。点击带防幽灵点击守卫（见 [rememberGuideTapGuard]）。
 */
@Composable
fun HomeFirstGuideOverlay(
    request: HomeGuideRequest,
    onOpenCard: () -> Unit,
) {
    val density = LocalDensity.current
    val canTap = rememberGuideTapGuard()
    var origin by remember { mutableStateOf(Offset.Zero) }

    // 引导必须通过点击进入高亮内容了结，返回键只消费不关闭。
    BackHandler { }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            // 全屏参与命中：任意位置轻点都进入高亮短剧。
            .pointerInput(Unit) { detectTapGestures { if (canTap()) onOpenCard() } }
            .background(Color.Black.copy(alpha = 0.6f)),
    ) {
        val cardTopLeft = request.cardBounds.topLeft - origin
        val cardX = with(density) { cardTopLeft.x.toDp() }
        val cardY = with(density) { cardTopLeft.y.toDp() }
        val cardW = with(density) { request.cardBounds.width.toDp() }
        val cardH = with(density) { request.cardBounds.height.toDp() }

        // 白色圆角描边只高亮第一张短剧卡片。
        Box(
            Modifier
                .offset(cardX - HighlightInset, cardY - HighlightInset)
                .size(cardW + HighlightInset * 2, cardH + HighlightInset * 2)
                .border(1.5.dp, Color.White, RoundedCornerShape(12.dp)),
        )

        // 原位复刻的第一张卡片（不受压暗/模糊影响）；点击与真实卡片同行为，直接开播。
        Box(
            Modifier
                .offset(cardX, cardY)
                .size(cardW, cardH),
        ) {
            DramaCard(
                drama = request.drama,
                onClick = { if (canTap()) onOpenCard() },
            )
        }

        // 无底色文案。长文案可换行，始终以底边定位，避免覆盖箭头及卡片。
        val hintStart = (cardX + cardW - 28.dp).coerceAtLeast(16.dp)
        var hintHeight by remember { mutableIntStateOf(0) }
        Text(
            text = request.hintText,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp,
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = hintStart.toPx().roundToInt(),
                        y = (cardTopLeft.y - (HighlightInset + HintTextGap).toPx() - hintHeight).roundToInt(),
                    )
                }
                .widthIn(max = (maxWidth - hintStart - 16.dp).coerceAtLeast(1.dp))
                .onSizeChanged { hintHeight = it.height }
                // 首帧未量到高度前不可见，避免位置跳变
                .graphicsLayer { alpha = if (hintHeight > 0) 1f else 0f },
        )

        Image(
            painter = painterResource(R.drawable.ic_home_guide_curve_arrow),
            contentDescription = null,
            modifier = Modifier
                .offset(cardX + cardW + 10.dp, cardY - HighlightInset - 20.dp)
                .size(HintArrowWidth, HintArrowHeight),
        )
    }
}

@Composable
internal fun homeGuideHintText(resolution: SpecialWithdrawTierResolution?): String? {
    val context = LocalContext.current
    val currency = LocalCurrencyController.current
    return homeGuideHintText(
        resolution,
        formatTierAmount = currency::formatTierAmount,
        remainingMessage = { episodes, amount -> context.getString(R.string.first_guide_home_hint, episodes, amount) },
        readyMessage = { context.getString(R.string.balance_tip_available) },
    )
}

internal fun homeGuideHintText(
    resolution: SpecialWithdrawTierResolution?,
    formatTierAmount: (WithdrawTier) -> String,
    remainingMessage: (Int, String) -> String,
    readyMessage: () -> String,
): String? = when (resolution) {
    is SpecialWithdrawTierResolution.Pending ->
        remainingMessage(resolution.remainingEpisodes, formatTierAmount(resolution.tier))
    is SpecialWithdrawTierResolution.Ready -> readyMessage()
    is SpecialWithdrawTierResolution.Unavailable, null -> null
}
