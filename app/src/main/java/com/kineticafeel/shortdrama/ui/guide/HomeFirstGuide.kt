package com.kineticafeel.shortdrama.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.ui.blockUnderlyingTouches
import com.kineticafeel.shortdrama.ui.components.DramaCard

/** 高亮边框相对卡片的外扩量。 */
internal val HighlightInset = 4.dp

/** 以网格可视区为基准，返回露出完整卡片和高亮框所需的上移像素。0 表示可以展示，null 表示上移也无法完整展示。 */
internal fun homeGuideScrollDistance(cardTop: Int, cardHeight: Int, viewportHeight: Int, inset: Int): Int? {
    if (cardHeight <= 0 || cardTop < inset || cardHeight + 2 * inset > viewportHeight) return null
    return (cardTop + cardHeight + inset - viewportHeight).coerceAtLeast(0)
}

/** 全屏拦截引导点击，内容区压暗，首卡和上方的奖励气泡保持高亮。
 * 只有点击遮罩和首卡才走 [onOpenCard]，底栏不透传，也不计为首卡点击。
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
            .blockUnderlyingTouches(),
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        val cardTopLeft = request.cardBounds.topLeft - origin
        val cardX = with(density) { cardTopLeft.x.toDp() }
        val cardY = with(density) { cardTopLeft.y.toDp() }
        val cardW = with(density) { request.cardBounds.width.toDp() }
        val cardH = with(density) { request.cardBounds.height.toDp() }

        val contentHeight = with(density) { (request.contentBottom - origin.y).toDp() }
        Box(
            Modifier.fillMaxWidth().height(contentHeight.coerceIn(0.dp, maxHeight))
                .background(Color(0xB8090406))
                .pointerInput(request.drama.id) { detectTapGestures { if (canTap()) onOpenCard() } },
        )

        val frame = RoundedCornerShape(14.dp)
        Box(
            Modifier
                .absoluteOffset(cardX - HighlightInset, cardY - HighlightInset)
                .size(cardW + HighlightInset * 2, cardH + HighlightInset * 2)
                .background(Color(0xFF181013), frame)
                .border(2.dp, Color(0xFFFF762F), frame)
                .padding(HighlightInset),
        ) {
            DramaCard(
                drama = request.drama,
                onClick = { if (canTap()) onOpenCard() },
            )
        }

        // 尖角始终紧贴首卡，较长的本地化文案向上扩展。
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val availableWidth = (maxWidth - 32.dp).coerceAtLeast(0.dp)
        val left = if (rtl) cardX + cardW - availableWidth else cardX
        Column(
            modifier = Modifier
                .absoluteOffset(x = left.coerceIn(0.dp, maxWidth - availableWidth))
                .width(availableWidth)
                .height((cardY - HighlightInset - 1.dp).coerceAtLeast(0.dp)),
            verticalArrangement = Arrangement.spacedBy((-1).dp, Alignment.Bottom),
        ) {
            val shape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .widthIn(min = 276.dp).heightIn(min = 48.dp)
                    .background(Brush.horizontalGradient(listOf(Color(0xFFEB6519), Color(0xFFDE2630))), shape)
                    .border(1.dp, Color(0xCCFFC888), shape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                Image(painterResource(R.drawable.sunset_home_coin), null, Modifier.size(34.dp))
                Text(
                    text = request.hintText,
                    color = Color(0xFFF7F8FA),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                )
            }
            Image(
                painterResource(R.drawable.sunset_guide_tail), null,
                Modifier.offset(x = cardW / 3),
            )
        }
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
