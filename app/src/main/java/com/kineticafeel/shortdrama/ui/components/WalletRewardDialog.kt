package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardCardTint
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple

/** Figma 2:3239 的现金到账样式。金额和余额均来自已提交的现金流水。 */
@Composable
internal fun CashReceiptDialog(amount: String, balance: String, onDismiss: () -> Unit) {
    WalletDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 148.dp)
                .widthIn(max = 315.dp).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.padding(top = 57.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.verticalGradient(0f to ReelPerksRewardCardTint, 0.52f to Color.White))
                    .padding(start = 20.dp, top = 85.dp, end = 20.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ProvideTextStyle(TextStyle(lineHeight = 38.sp, letterSpacing = 0.sp)) {
                    FittedAmountText(
                        text = "+$amount",
                        color = ReelPerksRewardPurple,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
                Text(
                    text = stringResource(R.string.reward_balance, balance),
                    color = Color(0xFF333333),
                    fontSize = 14.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp),
                )
                WalletDialogAction(
                    text = stringResource(android.R.string.ok),
                    onClick = onDismiss,
                    busy = false,
                    modifier = Modifier.padding(top = 24.dp),
                    minHeight = 42.dp,
                )
            }
            Image(
                painter = painterResource(R.drawable.reward_exchange_cash_chest),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.size(129.dp, 127.dp),
            )
            Image(
                painter = painterResource(R.drawable.reward_exchange_floating_bills),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.offset(y = 17.dp).padding(horizontal = 19.dp)
                    .widthIn(max = 276.dp).fillMaxWidth().height(84.dp),
            )
        }
    }
}

/** 到账弹窗显示已提交的金额。双倍入口只在调用方确认可补领时出现。 */
@Composable
internal fun CoinReceiptDialog(
    amount: String,
    balance: String,
    onDismiss: () -> Unit,
    doubleAmount: String? = null,
    onDouble: (() -> Unit)? = null,
    busy: Boolean = false,
) {
    val hasDouble = onDouble != null && doubleAmount != null
    WalletDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !busy,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 124.dp).widthIn(max = 315.dp).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.padding(top = 58.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.verticalGradient(
                        0f to ReelPerksRewardCardTint,
                        .58f to Color.White,
                    ))
                    .padding(start = 20.dp, top = 84.dp, end = 20.dp, bottom = if (hasDouble) 0.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val text = "+$amount"
                    val style = LocalTextStyle.current.copy(fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    val textWidth = rememberTextMeasurer().measure(text, style = style, softWrap = false).size.width
                    val reserved = with(LocalDensity.current) { 28.dp.roundToPx() }
                    val scale = ((constraints.maxWidth - reserved).toFloat() / textWidth.coerceAtLeast(1))
                        .coerceIn(0.1f, 1f)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RewardCoinIcon(Modifier.size(22.dp))
                        Text(text, color = Color(0xFFFF3763), style = style.copy(fontSize = 32.sp * scale),
                            lineHeight = 38.sp, maxLines = 1, softWrap = false)
                    }
                }
                if (balance.isNotBlank()) {
                    // 把金币置于本地化金额占位符内，维持阿拉伯语等语言的排版顺序。
                    val label = stringResource(R.string.reward_balance, "$RewardInlineCoin $balance")
                    Text(
                        text = rewardInlineCoin(label),
                        inlineContent = rewardInlineCoinContent(14),
                        color = Color(0xFF333333),
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
                if (hasDouble) {
                    WalletDialogAction(
                        text = stringResource(R.string.reward_double_extra, "$RewardInlineCoin${requireNotNull(doubleAmount)}"),
                        onClick = requireNotNull(onDouble),
                        busy = busy,
                        modifier = Modifier.padding(top = 30.dp),
                        showAd = true,
                        minHeight = 42.dp,
                    )
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 38.dp).padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val viewConfiguration = LocalViewConfiguration.current
                        val textViewConfiguration = remember(viewConfiguration) {
                            object : ViewConfiguration by viewConfiguration {
                                // 点击范围以文字布局为准，关闭 Compose 的自动热区扩展。
                                override val minimumTouchTargetSize = DpSize.Zero
                            }
                        }
                        CompositionLocalProvider(LocalViewConfiguration provides textViewConfiguration) {
                            Text(
                                text = stringResource(android.R.string.ok),
                                modifier = Modifier.clickable(enabled = !busy, role = Role.Button, onClick = onDismiss),
                                color = Color(0xFF999999),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                } else {
                    WalletDialogAction(
                        text = stringResource(android.R.string.ok),
                        onClick = onDismiss,
                        busy = busy,
                        modifier = Modifier.padding(top = 20.dp),
                        minHeight = 42.dp,
                    )
                }
            }
            Image(
                painter = painterResource(R.drawable.reward_receipt_floating_coins),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.padding(horizontal = 19.dp).offset(y = 18.dp)
                    .fillMaxWidth().height(84.dp),
            )
            Image(
                painter = painterResource(R.drawable.reward_receipt_chest),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.size(136.dp, 128.dp),
            )
        }
    }
}

@Composable
internal fun WalletDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        val baseContext = LocalContext.current
        val language = LocalAppLanguage.current
        val localized = remember(baseContext, language) { baseContext.appLocalizedContext(language) }
        CompositionLocalProvider(
            LocalContext provides localized,
            LocalConfiguration provides localized.resources.configuration,
            content = content,
        )
    }
}

@Composable
internal fun WalletDialogAction(
    text: String,
    onClick: () -> Unit,
    busy: Boolean,
    modifier: Modifier = Modifier,
    showAd: Boolean = false,
    enabled: Boolean = true,
    minHeight: Dp = 44.dp,
    background: Brush? = null,
    horizontalPadding: Dp = 12.dp,
    labelFontSize: TextUnit = 15.sp,
    disabledBackground: Color? = null,
) {
    val fill = if (!enabled && disabledBackground != null) {
        Modifier.background(disabledBackground)
    } else if (background == null) {
        Modifier.background(ReelPerksRewardPurple.copy(alpha = if (enabled) 1f else 0.55f))
    } else {
        Modifier.background(background, alpha = if (enabled) 1f else 0.55f)
    }
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = minHeight)
            .clip(RoundedCornerShape(if (background == null) 10.dp else 50.dp))
            .then(fill)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
        } else if (showAd) {
            WalletAdMark()
        }
        Text(rewardInlineCoin(text), inlineContent = rewardInlineCoinContent(16),
            color = Color.White, fontSize = labelFontSize, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun WalletAdMark(modifier: Modifier = Modifier.size(18.dp)) {
    Image(
        painter = painterResource(R.drawable.reward_ad_mark),
        contentDescription = stringResource(R.string.reward_ad_mark),
        modifier = modifier,
    )
}

@Composable
internal fun RewardCoinIcon(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.reward_receipt_coin), contentDescription = null, modifier = modifier)
}

internal const val RewardInlineCoin = "\uFFFC"

internal fun rewardInlineCoin(text: String) = buildAnnotatedString {
    val parts = text.split(RewardInlineCoin, limit = 2)
    append(parts.first())
    if (parts.size == 2) {
        appendInlineContent("coin", " ")
        append(parts.last())
    }
}

internal fun rewardInlineCoinContent(size: Int) = mapOf("coin" to InlineTextContent(
    Placeholder(size.sp, size.sp, PlaceholderVerticalAlign.TextCenter),
) { RewardCoinIcon(Modifier.size(size.dp)) })
