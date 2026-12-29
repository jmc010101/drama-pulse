package com.kineticafeel.shortdrama.ui.screens.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.WalletDialogAction
import com.kineticafeel.shortdrama.ui.components.coinCount
import com.kineticafeel.shortdrama.ui.theme.CoinGold
import com.kineticafeel.shortdrama.ui.theme.RewardSurface
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetMuted
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val AutoClaimCountdownSeconds = 5

internal enum class PlayerAutoClaimSource(val analyticsValue: String) {
    MANUAL("user_click"),
    AUTO_COUNTDOWN("countdown_auto"),
}

/**
 * 播放器奖励结算弹框。
 *
 * 弹框出现时播放器由上层暂停；主按钮继续复用环形入口的广告领取流程，
 * 返回键或点击遮罩仅关闭弹框，并由上层恢复原有播放状态。
 */
@Composable
internal fun PlayerAutoClaimProgressDialog(
    rewardAmount: Double,
    onClaim: (PlayerAutoClaimSource, countdownRemain: Int) -> Unit,
    onQuit: () -> Unit,
) {
    val language = LocalAppLanguage.current.contentTag
    val formattedAmount = coinCount(rewardAmount.toLong(), language)
    val sheetEnter = remember { Animatable(0f) }
    val coinEnter = remember { Animatable(0f) }
    val currentOnClaim by rememberUpdatedState(onClaim)
    // 这些状态属于“当前这一次弹框实例”。金额已经在弹框触发时预抽出，
    // 不能以 rewardAmount 为 key 重启动画和倒计时，否则视觉上会像连续拉起两次。
    var remainingSeconds by remember {
        mutableIntStateOf(AutoClaimCountdownSeconds)
    }
    var claimDispatched by remember { mutableStateOf(false) }
    val dispatchClaim: (PlayerAutoClaimSource) -> Unit = { source ->
        if (!claimDispatched) {
            claimDispatched = true
            currentOnClaim(source, remainingSeconds.coerceAtLeast(0))
        }
    }

    LaunchedEffect(Unit) {
        sheetEnter.snapTo(0f)
        coinEnter.snapTo(0f)
        launch {
            sheetEnter.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
        launch {
            delay(80)
            coinEnter.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.62f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    LaunchedEffect(Unit) {
        repeat(AutoClaimCountdownSeconds) {
            delay(1_000)
            if (claimDispatched) return@LaunchedEffect
            remainingSeconds -= 1
        }
        dispatchClaim(PlayerAutoClaimSource.AUTO_COUNTDOWN)
    }

    val ambient = rememberInfiniteTransition(label = "playerAutoClaimSettlementAmbient")
    val coinFloat by ambient.animateFloat(
        initialValue = -1.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "playerAutoClaimSettlementCoinFloat",
    )

    BackHandler(onBack = onQuit)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.70f))
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onQuit,
            ),
        contentAlignment = Alignment.Center,
    ) {
        SettlementContent(
            amount = formattedAmount,
            sheetEnter = sheetEnter.value,
            coinEnter = coinEnter.value,
            coinFloat = coinFloat,
            remainingSeconds = remainingSeconds,
            onClaim = { dispatchClaim(PlayerAutoClaimSource.MANUAL) },
            modifier = Modifier.systemBarsPadding().padding(16.dp).widthIn(max = 343.dp).clickable(
                interactionSource = null,
                indication = null,
                onClick = {},
            ),
        )
    }
}

@Composable
private fun SettlementContent(
    amount: String,
    sheetEnter: Float,
    coinEnter: Float,
    coinFloat: Float,
    remainingSeconds: Int,
    onClaim: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier.fillMaxWidth()
            .graphicsLayer {
                val value = sheetEnter.coerceIn(0f, 1f)
                alpha = value
                translationY = (1f - value) * 72.dp.toPx()
            }
            .clip(shape).background(RewardSurface).border(1.dp, SunsetOutline, shape)
            .verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.sunset_wallet),
            contentDescription = null,
            modifier = Modifier.size(90.dp).graphicsLayer {
                val value = coinEnter.coerceIn(0f, 1f)
                alpha = value
                scaleX = 0.78f + value * 0.22f
                scaleY = scaleX
                translationY = (1f - value) * -20.dp.toPx() + coinFloat.dp.toPx()
                rotationZ = (1f - value) * -4f
            },
        )
        Text(
            stringResource(R.string.player_auto_claim_settlement_title), color = Color.White,
            fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FittedAmountText(
                amount, CoinGold, 36.sp, FontWeight.Bold,
                Modifier.weight(1f, fill = false), TextAlign.Center,
            )
            Text(
                stringResource(R.string.player_auto_claim_settlement_pending),
                color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 110.dp).background(SunsetAction, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }
        Text(
            stringResource(R.string.player_auto_claim_settlement_subtitle),
            color = SunsetMuted, fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
        )
        WalletDialogAction(
            text = stringResource(R.string.player_auto_claim_settlement_claim, remainingSeconds.coerceAtLeast(0)),
            onClick = onClaim, busy = false, minHeight = 48.dp,
        )
        Text(
            stringResource(R.string.player_auto_claim_settlement_ad_hint), color = SunsetMuted,
            fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
        )
    }
}
