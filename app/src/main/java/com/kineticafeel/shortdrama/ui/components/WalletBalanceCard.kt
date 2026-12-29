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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetPanel
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import com.kineticafeel.shortdrama.ui.theme.WhiteAlpha10

internal val WalletGold = Color(0xFFFFD136)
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
    val shape = RoundedCornerShape(if (tasksStyle) 15.dp else 20.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(SunsetPanel)
            .border(1.dp, Color(0xA6924D32), shape).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(if (tasksStyle) 4.dp else 13.dp),
    ) {
        BalanceLine(
            icon = { RewardCoinIcon(Modifier.size(if (tasksStyle) 32.dp else 44.dp)) },
            title = stringResource(R.string.reward_coin_balance),
            amount = walletCoinNumber(coins),
            detail = estimatedCash.takeIf(String::isNotBlank)?.let { "≈$it" }.orEmpty(),
            action = stringResource(R.string.reward_exchange),
            actionNote = stringResource(R.string.reward_coin_minimum, walletCoinNumber(minimumCoins)),
            onAction = onExchange,
            primary = true,
            tasksStyle = tasksStyle,
        )
        if (tasksStyle) HorizontalDivider(color = WhiteAlpha10)
        BalanceLine(
            icon = { WalletCashIcon(Modifier.size(if (tasksStyle) 32.dp else 44.dp)) },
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
    val lightAction = !primary && tasksStyle
    val shape = RoundedCornerShape(14.dp)
    val panel = if (tasksStyle) Modifier else Modifier.background(Color(0x82190F11), shape)
        .border(1.dp, Color(0x26FFE9CF), shape)
    Row(
        modifier = Modifier.fillMaxWidth().then(panel).heightIn(min = if (tasksStyle) 61.dp else 97.dp)
            .padding(horizontal = if (tasksStyle) 4.dp else 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = TextSecondary, fontSize = 13.sp, lineHeight = 16.sp)
            if (tasksStyle) {
                BalanceAmount(amount, detail, 12.sp, TextSecondary)
            } else {
                FittedAmountText(amount, Color.White, 24.sp, FontWeight.Bold)
                if (detail.isNotBlank()) FittedAmountText(detail, TextSecondary, 12.sp, FontWeight.Normal)
            }
        }
        Column(Modifier.width(if (tasksStyle) 106.dp else 92.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(CircleShape)
                    .background(if (lightAction) SolidColor(Color(0xFFFFF4E7)) else SunsetAction)
                    .clickable(role = Role.Button, onClick = onAction).padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                FittedAmountText(action, if (lightAction) Color(0xFFCC301D) else Color.White, 14.sp, FontWeight.Bold,
                    textAlign = TextAlign.Center)
            }
            if (actionNote.isNotBlank()) {
                FittedAmountText(
                    actionNote, TextSecondary, 11.sp, FontWeight.Normal,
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
    Row(
        modifier = modifier
            .onGloballyPositioned { if (isCoin && visible) anchor?.bounds = it.boundsInRoot() }
            .height(48.dp).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = title },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isCoin) {
            Image(painterResource(R.drawable.sunset_home_coin), null, Modifier.size(24.dp))
        } else {
            Image(painterResource(R.drawable.sunset_home_cash), null, Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(if (isCoin) stringResource(R.string.reward_coin_label) else title, color = Color(0xFFFFDCC7),
                fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FittedAmountText(value, Color.White, 15.sp, FontWeight.Bold)
        }
    }
}

@Composable
private fun WalletCashIcon(modifier: Modifier) {
    Image(painterResource(R.drawable.reward_wallet_cash), contentDescription = null, modifier = modifier)
}

@Composable
internal fun walletCoinNumber(coins: Long): String = coinCount(coins, LocalAppLanguage.current.tag)
