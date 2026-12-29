package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.CoinGold
import com.kineticafeel.shortdrama.ui.theme.RewardSurface
import com.kineticafeel.shortdrama.ui.theme.SunsetAccent
import com.kineticafeel.shortdrama.ui.theme.SunsetMuted
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import com.kineticafeel.shortdrama.ui.theme.SunsetSecondary
import com.kineticafeel.shortdrama.ui.theme.SunsetSelection

@Composable
internal fun WatchAdsDoubleReceiptDialog(
    amount: String,
    doubleTotal: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onDouble: () -> Unit,
) {
    WalletDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(22.dp)
        Box(
            Modifier.padding(16.dp).widthIn(max = 343.dp).fillMaxWidth().clip(shape)
                .background(RewardSurface).border(1.dp, SunsetOutline, shape).verticalScroll(rememberScrollState()),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(151.dp, 123.dp)) {
                    RewardCoinIcon(Modifier.align(AbsoluteAlignment.TopLeft).size(117.dp, 110.dp))
                    Image(
                        painterResource(R.drawable.watch_ads_double_mark), null,
                        Modifier.align(AbsoluteAlignment.BottomRight).size(75.dp, 68.dp),
                    )
                }
                Text(
                    stringResource(R.string.watch_ads_make_double), color = Color.White,
                    fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(R.string.watch_ads_double_extra, amount), color = SunsetMuted,
                    fontSize = 14.sp, textAlign = TextAlign.Center,
                )
                Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RewardComparison(stringResource(R.string.watch_ads_earned), amount, false, Modifier.weight(1f))
                    Image(painterResource(R.drawable.ic_arrow_back), null, Modifier.size(16.dp).rotate(180f))
                    RewardComparison(stringResource(R.string.watch_ads_make_double), doubleTotal, true, Modifier.weight(1f))
                }
                WalletDialogAction(
                    stringResource(R.string.watch_ads_double_to, doubleTotal), onDouble, busy,
                    leadingIcon = { WalletAdMark() },
                )
                WalletDialogAction(
                    stringResource(R.string.watch_ads_keep, amount), onDismiss, busy = false,
                    enabled = !busy, background = SolidColor(SunsetSecondary),
                )
            }
            IconButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.align(Alignment.TopEnd)) {
                Image(painterResource(R.drawable.ic_close), stringResource(R.string.cd_close), Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun RewardComparison(label: String, amount: String, highlighted: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.background(if (highlighted) SunsetSelection else BackgroundBlack, shape)
            .border(1.dp, if (highlighted) SunsetAccent else SunsetOutline, shape)
            .padding(horizontal = 6.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RewardCoinIcon(Modifier.size(29.dp, 31.dp))
            FittedAmountText(
                amount, if (highlighted) CoinGold else Color.White,
                if (highlighted) 24.sp else 23.sp, FontWeight.ExtraBold,
                fillWidth = false,
            )
        }
    }
}
