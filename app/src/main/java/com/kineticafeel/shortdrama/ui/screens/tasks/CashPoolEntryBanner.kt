package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.RewardCoinIcon
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.ceil

private val CashPoolAmountFont = FontFamily(Font(R.font.racingsansone_regular))
private val CashPoolGold = Brush.verticalGradient(
    0.16f to Color(0xFFF8DD91), 0.35f to Color(0xFFF7CB67), 0.53f to Color(0xFFEB9512),
    0.76f to Color(0xFFFAD57A), 0.9f to Color(0xFFDE8203),
)

@Composable
internal fun CashPoolEntryBanner(
    poolAmount: String,
    participants: Int,
    expectedPrize: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = Locale.forLanguageTag(LocalAppLanguage.current.contentTag)
    val english = locale.language == "en"
    val displayCount = remember(locale, participants) { NumberFormat.getIntegerInstance(locale).format(participants) }
    val participantLabel = stringResource(
        if (english) R.string.tasks_pool_participants else R.string.cash_pool_participants, displayCount,
    ).uppercase(locale)
    val label = buildAnnotatedString {
        append(participantLabel)
        val start = participantLabel.indexOf(displayCount)
        if (start >= 0) addStyle(
            SpanStyle(color = Color(0xFFFFD174), fontSize = 20.sp, fontWeight = FontWeight.Black),
            start, start + displayCount.length,
        )
    }
    val gold = Brush.verticalGradient(listOf(Color(0xFFFFE69C), Color(0xFFFBB831)))
    val pill = RoundedCornerShape(50)
    val buttonTextColor = Color(0xFFB32817)
    BoxWithConstraints(
        modifier.fillMaxWidth().heightIn(min = 143.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF882B12), Color(0xFF351516)))).clickable(role = Role.Button, onClick = onClick),
    ) {
        // 以 343dp 宽的设计稿为基准，窄屏上奖杯和金币一起缩放。
        val artScale = minOf(1f, maxWidth / 343.dp)
        Box(
            Modifier.align(Alignment.CenterEnd).size(144.dp * artScale, 143.dp * artScale),
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            Image(
                painterResource(R.drawable.sunset_trophy), null,
                Modifier.absoluteOffset(15.dp * artScale, 9.dp * artScale)
                    .size(121.dp * artScale, 122.dp * artScale),
            )
            RewardCoinIcon(Modifier.absoluteOffset(y = 84.dp * artScale).size(30.dp * artScale))
            RewardCoinIcon(Modifier.absoluteOffset(104.dp * artScale, 100.dp * artScale).size(26.dp * artScale))
        }
        CompositionLocalProvider(LocalTextStyle provides TextStyle(
            fontStyle = FontStyle.Italic,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            textGeometricTransform = TextGeometricTransform(scaleX = 0.88f),
        )) {
            Column(
                Modifier.fillMaxWidth(0.58f).padding(start = 14.dp, top = 7.dp, end = 4.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy((-3).dp),
            ) {
                Text(
                    stringResource(R.string.reward_pool_title).uppercase(locale),
                    color = Color.White, fontSize = 18.sp, lineHeight = 19.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp, maxLines = 2,
                )
                Text(label, color = Color.White, fontSize = 13.sp, lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2)
                val textMeasurer = rememberTextMeasurer()
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val style = LocalTextStyle.current.copy(
                        fontFamily = CashPoolAmountFont, fontStyle = FontStyle.Normal,
                        fontSize = 30.sp, lineHeight = 30.sp,
                        shadow = with(LocalDensity.current) {
                            Shadow(Color(0xFF823A08), Offset(0.5.dp.toPx(), 1.dp.toPx()), 0.5.dp.toPx())
                        },
                    )
                    val width = textMeasurer.measure(poolAmount, style, softWrap = false).size.width
                    val scale = (constraints.maxWidth.toFloat() / width.coerceAtLeast(1)).coerceAtMost(1f)
                    BasicText(poolAmount, style = style.copy(brush = CashPoolGold, fontSize = 30.sp * scale),
                        maxLines = 1, softWrap = false)
                }
                val estimateLabel = stringResource(
                    if (english) R.string.tasks_pool_split else R.string.cash_pool_estimate,
                ).uppercase(locale)
                val estimateStyle = LocalTextStyle.current.copy(
                    color = Color.White, fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        estimateLabel,
                        style = estimateStyle,
                        modifier = Modifier.weight(1f, fill = false).layout { measurable, constraints ->
                            // 文案换行后，金额与最长一行保持固定间距。
                            val lines = textMeasurer.measure(estimateLabel, estimateStyle, constraints = constraints)
                            val longestLine = (0 until lines.lineCount).maxOfOrNull {
                                lines.getLineRight(it) - lines.getLineLeft(it)
                            } ?: 0f
                            val width = ceil(longestLine).toInt().coerceIn(constraints.minWidth, constraints.maxWidth)
                            val label = measurable.measure(constraints.copy(maxWidth = width))
                            layout(label.width, label.height) { label.placeRelative(0, 0) }
                        },
                    )
                    Box(
                        Modifier.widthIn(min = 45.dp).heightIn(min = 20.dp).background(gold, pill).padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(expectedPrize, color = buttonTextColor, fontSize = 13.sp,
                            lineHeight = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    }
                }
                Box(
                    Modifier.padding(top = 8.dp).widthIn(max = 161.dp).fillMaxWidth()
                        .background(Color(0xFFFFF4E7), pill).padding(bottom = 2.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 30.dp).background(Color(0xFFFFF4E7), pill)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val text = if (english) stringResource(R.string.tasks_pool_join, poolAmount)
                        else stringResource(R.string.reward_pool_action).uppercase(locale)
                        FittedAmountText(text, buttonTextColor, 13.sp, FontWeight.Black, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
