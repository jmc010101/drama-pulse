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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.components.coinCount
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SettlementSheetShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
private val SettlementButtonShape = RoundedCornerShape(percent = 50)
private val SettlementButtonGradient = Brush.horizontalGradient(
    listOf(Color(0xFFFF1E38), Color(0xFFFF914D)),
)
private const val AutoClaimCountdownSeconds = 5

internal enum class PlayerAutoClaimSource(val analyticsValue: String) {
    MANUAL("user_click"),
    AUTO_COUNTDOWN("countdown_auto"),
}

/**
 * Figma 3952:496 的播放器奖励结算弹框。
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
    val (currencySymbol, amount) = remember(formattedAmount) {
        splitCurrencyAmount(formattedAmount)
    }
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
        contentAlignment = Alignment.BottomCenter,
    ) {
        SettlementContent(
            currencySymbol = currencySymbol,
            amount = amount,
            sheetEnter = sheetEnter.value,
            coinEnter = coinEnter.value,
            coinFloat = coinFloat,
            remainingSeconds = remainingSeconds,
            onClaim = { dispatchClaim(PlayerAutoClaimSource.MANUAL) },
            modifier = Modifier.clickable(
                interactionSource = null,
                indication = null,
                onClick = {},
            ),
        )
    }
}

@Composable
private fun SettlementContent(
    currencySymbol: String,
    amount: String,
    sheetEnter: Float,
    coinEnter: Float,
    coinFloat: Float,
    remainingSeconds: Int,
    onClaim: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(482.dp)
            .graphicsLayer {
                val value = sheetEnter.coerceIn(0f, 1f)
                alpha = value
                translationY = (1f - value) * 72.dp.toPx()
                transformOrigin = TransformOrigin(0.5f, 1f)
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(425.dp)
                .offset(y = 87.dp)
                .clip(SettlementSheetShape)
                .background(Color(0xFFFDFDFD)),
        )

        Image(
            painter = painterResource(R.drawable.player_auto_claim_settlement_mask),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .height(425.dp)
                .offset(y = 87.dp)
                .clip(SettlementSheetShape),
        )

        Image(
            painter = painterResource(R.drawable.player_auto_claim_settlement_coin),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(170.dp)
                .graphicsLayer {
                    val value = coinEnter.coerceIn(0f, 1f)
                    alpha = value
                    scaleX = 0.78f + value * 0.22f
                    scaleY = 0.78f + value * 0.22f
                    translationY = (1f - value) * -20.dp.toPx() + coinFloat.dp.toPx()
                    rotationZ = (1f - value) * -4f
                },
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 170.dp)
                .padding(horizontal = 32.dp),
        ) {
            Text(
                text = stringResource(R.string.player_auto_claim_settlement_title),
                color = Color(0xFF222222),
                fontSize = 20.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = stringResource(R.string.player_auto_claim_settlement_subtitle),
                color = Color(0xFF666666),
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 282.dp),
        ) {
            if (currencySymbol.isNotEmpty()) {
                Text(
                    text = currencySymbol,
                    color = Color(0xFFFF3D68),
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Text(
                text = amount,
                color = Color(0xFFFF3D68),
                fontSize = 46.sp,
                lineHeight = 55.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(x = 86.dp, y = 260.dp)
                .size(width = 64.dp, height = 34.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.player_auto_claim_settlement_pending),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                text = stringResource(R.string.player_auto_claim_settlement_pending),
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.padding(top = 5.dp),
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 365.dp)
                .padding(horizontal = 32.dp)
                .fillMaxWidth()
                .height(52.dp)
                .clip(SettlementButtonShape)
                .background(SettlementButtonGradient)
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = onClaim,
                ),
        ) {
            Text(
                text = stringResource(
                    R.string.player_auto_claim_settlement_claim,
                    remainingSeconds.coerceAtLeast(0),
                ),
                color = Color.White,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }

        Text(
            text = stringResource(R.string.player_auto_claim_settlement_ad_hint),
            color = Color(0xFF999999),
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 438.dp)
                .padding(horizontal = 24.dp),
        )
    }
}

private fun splitCurrencyAmount(formattedAmount: String): Pair<String, String> {
    val firstDigit = formattedAmount.indexOfFirst(Char::isDigit)
    if (firstDigit <= 0) return "" to formattedAmount.trim()
    return formattedAmount.substring(0, firstDigit).trim() to
        formattedAmount.substring(firstDigit).trim()
}
