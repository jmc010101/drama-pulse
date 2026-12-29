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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple

internal val WalletGold = Color(0xFFFFD136)
private val WalletCardShape = RoundedCornerShape(14.dp)
private val WalletCardBase = Color(0xFF1E1538)
private val WalletDetailColor = Color(0xFFAD9DC5)
private val TasksWalletBackground = Brush.verticalGradient(
    0f to Color(0xFF5F38A1), 0.055f to Color(0xFF452A77), 0.16f to Color(0xFF302054),
    0.5f to Color(0xFF261845), 0.7f to Color(0xFF20143D), 0.9f to Color(0xFF20143D),
    0.94f to Color(0xFF251744), 1f to Color(0xFF3A2266),
)
private val TasksWalletGlow = Brush.horizontalGradient(
    0f to Color(0x668746E5), 0.025f to Color(0x258746E5), 0.055f to Color(0x008746E5),
    0.945f to Color(0x008746E5), 0.975f to Color(0x258746E5), 1f to Color(0x668746E5),
)

/** 两处资源栏共用排版，预估及起兑门槛由调用方传入当前生效值。 */
@Composable
internal fun WalletBalanceCard(
    coins: Long,
    cash: String,
    estimatedCash: String,
    minimumCoins: Long,
    onExchange: () -> Unit,
    onWithdraw: () -> Unit,
    modifier: Modifier = Modifier,
    tasksStyle: Boolean = false,
) {
    val surface = if (tasksStyle) {
        Modifier.clip(RoundedCornerShape(12.dp)).background(TasksWalletBackground).background(TasksWalletGlow)
    } else {
        Modifier.clip(WalletCardShape)
            .background(WalletCardBase)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF614889), Color(0xFF361C69), Color.Transparent),
                        center = Offset(size.width * 0.40f, 0f),
                        radius = size.width * 0.55f,
                    ),
                )
            }
            .border(1.dp, Color(0xFF3F2B61), WalletCardShape)
    }
    Column(modifier.fillMaxWidth().then(surface).padding(horizontal = 12.dp)) {
        BalanceLine(
            icon = { RewardCoinIcon(Modifier.size(width = 27.dp, height = 28.dp)) },
            title = stringResource(R.string.reward_coin_balance),
            amount = walletCoinNumber(coins),
            detail = estimatedCash.takeIf(String::isNotBlank)?.let { "≈$it" }.orEmpty(),
            action = stringResource(R.string.reward_exchange),
            actionNote = stringResource(R.string.reward_coin_minimum, walletCoinNumber(minimumCoins)),
            onAction = onExchange,
            primary = true,
            tasksStyle = tasksStyle,
        )
        HorizontalDivider(color = Color.White.copy(alpha = if (tasksStyle) 0.15f else 0.12f))
        BalanceLine(
            icon = { WalletCashIcon(Modifier.size(width = 30.dp, height = 28.dp)) },
            title = stringResource(R.string.reward_cash_balance),
            amount = cash,
            action = stringResource(R.string.withdraw),
            onAction = onWithdraw,
            tasksStyle = tasksStyle,
        )
    }
}

@Composable
private fun BalanceLine(
    icon: @Composable () -> Unit,
    title: String,
    amount: String,
    action: String,
    onAction: () -> Unit,
    tasksStyle: Boolean,
    detail: String = "",
    actionNote: String = "",
    primary: Boolean = false,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val detailColor = if (tasksStyle) Color.White.copy(alpha = 0.5f) else WalletDetailColor
    val labelSize = if (tasksStyle) 13.sp else 12.sp
    val buttonColor = if (primary) Color.White else ReelPerksRewardPurple
    val buttonBackground = if (primary) {
        Brush.verticalGradient(listOf(Color(0xFF6A54E5), Color(0xFF3F26BA)))
    } else {
        Brush.verticalGradient(listOf(Color.White, Color.White))
    }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = if (tasksStyle) 75.5.dp else 76.dp)
            .padding(horizontal = 7.dp, vertical = if (tasksStyle) 2.dp else 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            icon()
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = labelSize, lineHeight = if (tasksStyle) 16.sp else 14.sp)
            BalanceAmount(amount, detail, labelSize, detailColor)
        }
        Column(
            modifier = Modifier.width(105.dp).padding(top = when {
                !primary -> 0.dp
                tasksStyle -> 17.dp
                else -> 12.dp
            }),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(buttonBackground)
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            ) {
                val textWidth = LocalDensity.current.let { density ->
                    val style = LocalTextStyle.current.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    val width = rememberTextMeasurer().measure(action, style, softWrap = false).size.width
                    with(density) { width.toDp() }
                }
                FittedAmountText(
                    action, buttonColor, 14.sp, FontWeight.Medium,
                    // 给箭头保留完整的 18 dp，长译文由按钮文字自行缩放。
                    modifier = Modifier.width(textWidth.coerceAtMost(63.dp)),
                )
                Icon(
                    // 两个按钮复用 Figma 导出的同一枚圆角箭头，颜色随按钮切换。
                    painterResource(R.drawable.ic_wallet_arrow),
                    contentDescription = null,
                    tint = buttonColor,
                    modifier = Modifier.size(18.dp).then(if (rtl) Modifier.rotate(180f) else Modifier),
                )
            }
            if (actionNote.isNotBlank()) {
                FittedAmountText(
                    actionNote, detailColor, if (tasksStyle) 11.sp else 10.sp, FontWeight.Normal,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun BalanceAmount(amount: String, detail: String, detailSize: TextUnit, detailColor: Color) {
    val amountStyle = LocalTextStyle.current.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
    val detailStyle = LocalTextStyle.current.copy(fontSize = detailSize, fontWeight = FontWeight.Normal)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val rowWidth = measurer.measure(amount, amountStyle, softWrap = false).size.width +
            measurer.measure(detail, detailStyle, softWrap = false).size.width +
            with(LocalDensity.current) { 6.dp.roundToPx() }
        if (detail.isNotEmpty() && rowWidth <= constraints.maxWidth) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(amount, color = Color.White, style = amountStyle, modifier = Modifier.alignByBaseline())
                Text(detail, color = detailColor, style = detailStyle, modifier = Modifier.alignByBaseline())
            }
        } else {
            Column {
                FittedAmountText(amount, Color.White, 24.sp, FontWeight.SemiBold)
                if (detail.isNotEmpty()) {
                    FittedAmountText(detail, detailColor, detailSize, FontWeight.Normal)
                }
            }
        }
    }
}

/** Discover 上的金币胶囊登记飞行动效的落点。现金胶囊仍打开提现。 */
@Composable
internal fun WalletBadge(
    value: String,
    isCoin: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val anchor = LocalBalanceBadgeAnchor.current
    val visible = LocalTabVisible.current
    val title = stringResource(if (isCoin) R.string.reward_coin_balance else R.string.reward_cash_balance)
    val style = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium)
    val valueWidthPx = rememberTextMeasurer().measure(value, style, softWrap = false).size.width
    val labelWidth = with(LocalDensity.current) { valueWidthPx.toDp() }
    Row(
        modifier = modifier
            .onGloballyPositioned { if (isCoin && visible) anchor?.bounds = it.boundsInRoot() }
            .height(32.dp)
            .widthIn(min = 80.dp, max = 122.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = title }
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 23.dp, height = 19.dp), contentAlignment = Alignment.Center) {
            // 首页资源栏使用单枚金星金币，两种素材按相同高度居中，保留素材的宽高比。
            if (isCoin) {
                RewardCoinIcon(Modifier.size(19.dp))
            } else {
                WalletCashIcon(Modifier.fillMaxWidth().height(19.dp))
            }
        }
        FittedAmountText(value, WalletGold, 12.sp, FontWeight.Medium, Modifier.width(labelWidth))
    }
}

@Composable
private fun WalletCashIcon(modifier: Modifier) {
    Image(painterResource(R.drawable.reward_wallet_cash), contentDescription = null, modifier = modifier)
}

@Composable
internal fun walletCoinNumber(coins: Long): String = coinCount(coins, LocalAppLanguage.current.tag)
