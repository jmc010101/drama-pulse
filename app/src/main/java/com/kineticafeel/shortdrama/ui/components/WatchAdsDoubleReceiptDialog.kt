package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R

private val DoubleCardGutter = 24.dp
private val DoubleCardTop = 101.dp

@Composable
internal fun WatchAdsDoubleReceiptDialog(
    amount: String,
    doubleTotal: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onDouble: () -> Unit,
) {
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.widthIn(max = 315.dp + DoubleCardGutter * 2).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(bottom = 67.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.padding(start = DoubleCardGutter, end = DoubleCardGutter, top = DoubleCardTop)
                    .fillMaxWidth().background(
                        Brush.verticalGradient(0f to Color(0xFFD7D5FF), .526f to Color.White),
                        RoundedCornerShape(12.dp),
                    )
                    .padding(start = 20.dp, end = 20.dp, top = 68.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.watch_ads_unlocked), color = Color(0xFF793A07),
                    fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 138.dp)
                        .background(Brush.verticalGradient(listOf(Color(0xFFFFE69C), Color(0xFFFFCF65))), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
                BasicText(
                    stringResource(R.string.watch_ads_earned), modifier = Modifier.padding(top = 12.dp),
                    style = TextStyle(
                        brush = Brush.verticalGradient(listOf(Color(0xFF7030B5), Color(0xFF8D44C2))),
                        fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                    ),
                )
                DoubleRewardAmount(amount)
                Row(
                    Modifier.padding(top = 2.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(15.dp), tint = Color(0xFF44C925))
                    Text(stringResource(R.string.watch_ads_coins_added), color = Color(0xFFB5ADCD),
                        fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)
                }
                DoubleRewardOffer(amount)
                DoubleRewardAction(doubleTotal, busy, onDouble)
                Text(
                    stringResource(R.string.watch_ads_keep, amount), color = Color(0xFF999999),
                    fontSize = 16.sp, lineHeight = 19.sp, textDecoration = TextDecoration.Underline,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clickable(enabled = !busy, role = Role.Button, onClick = onDismiss)
                        .padding(start = 6.dp, end = 6.dp, top = 15.dp, bottom = 12.dp),
                )
            }
            Image(
                painterResource(R.drawable.watch_ads_double_light), null, Modifier.size(259.dp, 153.dp),
                alignment = Alignment.TopCenter, contentScale = ContentScale.FillWidth,
            )
            Image(painterResource(R.drawable.watch_ads_double_coins), null,
                Modifier.padding(top = 48.dp).size(188.dp, 117.dp))
            IconButton(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.align(AbsoluteAlignment.TopRight)
                    // Figma 994:837 的图标中心位于卡片右上角向左 12 dp、向下 11 dp。
                    .absoluteOffset(x = 12.dp - DoubleCardGutter, y = DoubleCardTop + 11.dp - 24.dp)
                    .size(48.dp),
            ) {
                Image(painterResource(R.drawable.reward_spin_close), stringResource(R.string.cd_close),
                    Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun DoubleRewardAmount(amount: String) {
    Row(
        Modifier.padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RewardCoinIcon(Modifier.size(36.dp))
        // 金币与金额按实际总宽度居中，只有长金额才缩小。
        BoxWithConstraints {
            val text = "+$amount"
            val style = TextStyle(
                brush = Brush.verticalGradient(listOf(Color(0xFFF9A220), Color(0xFFFBAF07))),
                fontSize = 40.sp, lineHeight = 47.sp, fontWeight = FontWeight.Black, letterSpacing = (-2).sp,
                shadow = with(LocalDensity.current) { Shadow(Color(0xFFFF6C10), Offset(0f, 1.dp.toPx()), 1.dp.toPx()) },
            )
            val width = rememberTextMeasurer().measure(text, style, softWrap = false).size.width
            val scale = (constraints.maxWidth.toFloat() / width.coerceAtLeast(1)).coerceAtMost(1f)
            BasicText(text, style = style.copy(fontSize = 40.sp * scale, letterSpacing = (-2).sp * scale),
                maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun DoubleRewardOffer(amount: String) {
    val title = stringResource(R.string.watch_ads_make_double)
    val description = stringResource(R.string.watch_ads_double_extra, amount)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).background(Color(0xFFEEE5FC), RoundedCornerShape(8.dp))
            .padding(start = 3.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.watch_ads_double_mark), null, Modifier.size(47.dp, 37.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                buildAnnotatedString {
                    append(title)
                    val gold = Brush.verticalGradient(listOf(Color(0xFFF0CF4C), Color(0xFFE39222)))
                    addStyle(SpanStyle(brush = gold, fontWeight = FontWeight.Bold), title.lastIndexOf(' ') + 1, length)
                },
                color = Color(0xFF5E28A1), fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                buildAnnotatedString {
                    append(description)
                    val start = description.indexOf(amount)
                    if (start >= 0) addStyle(SpanStyle(color = Color(0xFFFFB107)), start, start + amount.length)
                },
                color = Color(0xFF9585BD), fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun DoubleRewardAction(doubleTotal: String, busy: Boolean, onDouble: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 46.dp)
            .drawWithCache {
                val radius = 10.dp.toPx()
                val shadow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.White.toArgb()
                    setShadowLayer(6.dp.toPx(), 0f, 4.dp.toPx(), Color(0xFFC6ABF6).toArgb())
                }
                onDrawBehind {
                    drawContext.canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, shadow)
                }
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF8A64FB), Color(0xFF5A20F9))))
            .border(1.dp, Color.White, shape)
            .clickable(enabled = !busy, role = Role.Button, onClick = onDouble)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
        } else {
            WalletAdMark(Modifier.size(24.dp))
        }
        Text(stringResource(R.string.watch_ads_double_to, doubleTotal), color = Color.White,
            fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}
