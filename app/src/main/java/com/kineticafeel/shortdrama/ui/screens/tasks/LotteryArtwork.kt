package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.RewardCoinIcon

@Composable
internal fun LotteryHeader(amount: String, won: Boolean?) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        if (won == null) {
            Image(painterResource(R.drawable.lottery_chest_glow), null,
                Modifier.absoluteOffset(y = 33.dp).size(260.dp, 140.dp))
            Box(Modifier.absoluteOffset(x = (-2).dp, y = 8.dp).size(239.dp, 126.dp)) {
                Image(painterResource(R.drawable.lottery_chest), null, Modifier.matchParentSize())
                TicketAmount(amount, Modifier.align(AbsoluteAlignment.TopLeft)
                    .absoluteOffset(141.dp, 60.dp).size(57.dp, 25.dp))
            }
        } else {
            Image(painterResource(if (won) R.drawable.lottery_won_glow else R.drawable.lottery_lost_glow),
                null, Modifier.size(343.dp, 200.dp))
            if (won) {
                RewardCoinIcon(Modifier.absoluteOffset((-111).dp, 90.dp).size(34.dp).rotate(14f))
                RewardCoinIcon(Modifier.absoluteOffset(103.dp, 63.dp).size(31.dp).rotate(-14f))
                CashPassArtwork(amount, Modifier.absoluteOffset(y = 10.dp).size(212.52.dp, 138.dp))
            } else {
                Image(painterResource(R.drawable.sunset_try), null,
                    Modifier.absoluteOffset(y = 7.dp).size(146.dp))
            }
        }
    }
}

/** 奖格和中奖弹窗使用同一组钞票与资格券，按券面宽度等比布局。 */
@Composable
internal fun CashPassArtwork(amount: String, modifier: Modifier) {
    BoxWithConstraints(modifier.aspectRatio(77f / 50f), contentAlignment = AbsoluteAlignment.TopLeft) {
        val scale = maxWidth / 77.dp
        Image(painterResource(R.drawable.reward_wallet_cash), null,
            Modifier.absoluteOffset(x = (-2).dp * scale).requiredSize(56.dp * scale))
        Image(painterResource(R.drawable.lottery_pass), amount,
            Modifier.absoluteOffset(x = 31.dp * scale).size(46.dp * scale, 50.dp * scale))
        // 印尼盾等长金额在小奖格里向左延展，保留完整数字，不缩写或取整。
        val labelWidth = if (maxWidth < 100.dp && amount.length > 7) 62.dp else 34.dp
        TicketAmount(amount, Modifier.absoluteOffset((69.5.dp - labelWidth) * scale, 25.dp * scale)
            .size(labelWidth * scale, 16.5.dp * scale))
    }
}

private val TicketFont = FontFamily(Font(R.font.racingsansone_regular))

// 设计稿的两张原图都带有美元示例金额。其他档位和市场必须完整覆盖印字，保留实际币种与金额。
@Composable
private fun TicketAmount(amount: String, modifier: Modifier) {
    if (amount == "\$200") return
    BoxWithConstraints(
        modifier.clearAndSetSemantics {}.background(
            Brush.verticalGradient(listOf(Color(0xFFFFED68), Color(0xFFFFD62B))),
            RoundedCornerShape(18),
        ),
        contentAlignment = Alignment.Center,
    ) {
        val size = with(LocalDensity.current) { (maxHeight * 0.87f).toSp() }
        ProvideTextStyle(TextStyle(fontFamily = TicketFont, lineHeight = size)) {
            FittedAmountText(amount, Color(0xFF411304), size, FontWeight.Normal,
                modifier = Modifier.fillMaxWidth(0.95f), textAlign = TextAlign.Center)
        }
    }
}
