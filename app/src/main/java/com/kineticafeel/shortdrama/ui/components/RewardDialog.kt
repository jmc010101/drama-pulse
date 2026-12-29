package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.data.MoneyDisplay
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardCardTint
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private val BalanceGray = Color.Black
private val RewardScrim = Color(0xB3000000)

private val DialogWidth = 315.dp
private val DialogLift = (-70).dp
private val CardHeight = 239.dp
private val CardRadius = 12.dp
private val ChestTopOverhang = 54.dp
private val ChestWidth = 129.dp
private val ChestHeight = 127.dp
private val ButtonHeight = 42.dp

/**
 * 从宝箱里迸出的钞票：相对宝箱中心的落点偏移、尺寸、最终倾角、上下浮动方向。
 * 开箱时由中心向各落点「炸开」，落定后做轻微错相浮动，营造钱币四溅的喜悦感。
 */
private data class BurstBill(
    val dx: androidx.compose.ui.unit.Dp,
    val dy: androidx.compose.ui.unit.Dp,
    val width: androidx.compose.ui.unit.Dp,
    val height: androidx.compose.ui.unit.Dp,
    val angle: Float,
    val floatDir: Float,
    val imageRes: Int,
)

private val BurstBills = listOf(
    BurstBill((-84).dp, (-29).dp, 21.dp, 32.dp, -18f, 1f, R.mipmap.reward_bill_1),
    BurstBill((-80).dp, 30.dp, 13.dp, 16.dp, 9f, -1f, R.mipmap.reward_bill_2),
    BurstBill(84.dp, 30.dp, 21.dp, 16.dp, 12f, 1f, R.mipmap.reward_bill_3),
    BurstBill((-126).dp, 16.dp, 25.dp, 13.dp, -9f, -1f, R.mipmap.reward_bill_4),
    BurstBill(95.dp, (-35).dp, 31.dp, 23.dp, 16f, 1f, R.mipmap.reward_bill_5),
    BurstBill(123.dp, (-2).dp, 30.dp, 22.dp, 21f, -1f, R.mipmap.reward_bill_6),
)

/**
 * 通用「获得奖励」弹框：淡紫→白渐变卡片 + 探出顶部的宝箱（开箱迸钱动画）+ 大号 +金额（数字滚动）
 * + 余额行 + 紫色确认按钮。设计见 Figma「奖励到账弹窗」。
 *
 * 全 App 现金奖励提示统一用它（新人奖励 / 自动签到 / 手动领取），仅金额、余额不同，样式一致。
 * 金额从 0 滚动到 [amount]，给到账一个「累加」的反馈。
 *
 * 注意：文案均由调用方在「已应用 App 语言」的作用域内用 stringResource 解析后传入。
 * Dialog 会新建窗口、其内部 stringResource 会回退到设备语言而非 App 所选语言，故不在此内部解析。
 * 金额格式化为纯函数 [formatAmount]（默认按美元完整格式 [MoneyDisplay.Usd]），不依赖 Dialog 内的资源解析；
 * 巴西等需换算币种的场景由调用方传入 `LocalCurrencyController.current::format`。
 *
 * @param amount       到账金额（元），数字从 0 滚动到此值
 * @param balanceText  已解析的余额行文案（如「Balance R$84.41」）；null 则不显示余额行
 * @param confirmText  确认按钮文案
 * @param formatAmount 金额格式化（纯函数，默认完整格式 $8.00）
 */
@Composable
fun RewardDialog(
    amount: Double,
    balanceText: String?,
    confirmText: String,
    onDismiss: () -> Unit,
    formatAmount: (Double) -> String = { MoneyDisplay.Usd.format(it) },
) {
    // 多段动画叠加，给开箱到账一个「弹入 + 迸钱 + 跳数 + 落定回弹」的高级感：
    //  - appear：宝箱弹性放大入场（带轻微过冲）。
    //  - burst：钞票从宝箱中心炸向各落点（弹性，略过冲再收）。
    //  - count：金额从 0 跳到目标；整额时按整数跳（不出现 $5.43 这种分位抖动）。
    //  - punch：数字落定后金额再轻弹一下作为强调。
    val appear = remember { Animatable(0.6f) }
    val burst = remember { Animatable(0f) }
    val count = remember { Animatable(0f) }
    val punch = remember { Animatable(1f) }
    LaunchedEffect(amount) {
        appear.snapTo(0.6f)
        burst.snapTo(0f)
        count.snapTo(0f)
        punch.snapTo(1f)
        launch {
            appear.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow))
        }
        launch {
            burst.animateTo(1f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessLow))
        }
        count.animateTo(amount.toFloat(), tween(durationMillis = 800, delayMillis = 160, easing = FastOutSlowInEasing))
        punch.animateTo(1.14f, tween(durationMillis = 110, easing = FastOutSlowInEasing))
        punch.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
    }

    // 落定后的持续浮动相位：宝箱轻微上下浮，钞票按各自方向错相飘动。
    val floatPhase by rememberInfiniteTransition(label = "rewardFloat").animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(durationMillis = 2600, easing = LinearEasing)),
        label = "rewardFloatPhase",
    )

    // 整额提现金额滚动期间按整数推进，再由 formatAmount 输出最终币种样式。
    val isWhole = amount % 1.0 == 0.0
    val rollingValue = if (isWhole) count.value.toLong().toDouble() else count.value.toDouble()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(RewardScrim),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 30.dp)
                    .offset(y = DialogLift),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = DialogWidth)
                        .fillMaxWidth()
                        .height(ChestTopOverhang + CardHeight),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    // 卡片：下移 ChestTopOverhang，给宝箱探出顶部留白；淡紫→白竖向渐变。
                    Column(
                        modifier = Modifier
                            .padding(top = ChestTopOverhang)
                            .fillMaxWidth()
                            .height(CardHeight)
                            .clip(RoundedCornerShape(CardRadius))
                            .background(Brush.verticalGradient(0f to ReelPerksRewardCardTint, 0.53f to Color.White))
                            .padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(88.dp))
                        Text(
                            text = "+" + formatAmount(rollingValue),
                            color = ReelPerksRewardPurple,
                            fontSize = 32.sp,
                            lineHeight = 38.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.graphicsLayer {
                                val s = appear.value * punch.value
                                scaleX = s
                                scaleY = s
                            },
                        )
                        Spacer(Modifier.height(16.dp))
                        if (balanceText != null) {
                            Text(
                                text = balanceText,
                                color = BalanceGray,
                                fontSize = 14.sp,
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.Normal,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(ButtonHeight)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ReelPerksRewardPurple)
                                .noRippleClickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = confirmText,
                                color = Color.White,
                                fontSize = 16.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    // 宝箱 + 迸出的钞票：作为卡片的兄弟节点叠在最上层，不被卡片圆角裁剪。
                    BurstBills.forEachIndexed { index, bill ->
                        Image(
                            painter = painterResource(bill.imageRes),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = ChestHeight / 2 - bill.height / 2)
                                .size(bill.width, bill.height)
                                .graphicsLayer {
                                    val b = burst.value
                                    val bob = sin(floatPhase + index) * 3.dp.toPx() * bill.floatDir * appear.value
                                    translationX = bill.dx.toPx() * b
                                    translationY = bill.dy.toPx() * b + bob
                                    scaleX = b
                                    scaleY = b
                                    rotationZ = bill.angle * (1f - b)
                                    alpha = b.coerceIn(0f, 1f)
                                },
                        )
                    }
                    Image(
                        painter = painterResource(R.drawable.reward_chest_purple),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .size(ChestWidth, ChestHeight)
                            .graphicsLayer {
                                scaleX = appear.value
                                scaleY = appear.value
                                translationY = sin(floatPhase) * 4.dp.toPx() * appear.value
                            },
                    )
                }
            }
        }
    }
}
