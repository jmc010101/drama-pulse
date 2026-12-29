package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.theme.CoinGold
import com.kineticafeel.shortdrama.ui.theme.WhiteAlpha10
import kotlinx.coroutines.launch

/**
 * 金币余额胶囊：金币图标「呼吸 + 周期翻转」，余额数字首次加载从 0 滚动到当前余额。
 *
 * 余额读全 App 唯一的 [BalanceStore]（与 Tasks / Profile 同源），余额变化时数字从当前值平滑过渡，
 * 且在余额「增加」时整个胶囊弹跳强调一次（配合新人奖励等金额飞入的落定反馈）。
 * 自身可见时把 bounds 上报给 [LocalBalanceBadgeAnchor]，作为奖励飞行动画的落点。
 * 翻转/呼吸在 graphicsLayer 阶段读取，逐帧只重绘；数字滚动需逐帧更新文本，故走重组（仅一个 Text）。
 */
@Composable
fun CoinBalance(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val balanceStore = remember { BalanceStore.get(context) }
    val balance by balanceStore.balance.collectAsState(initial = null)
    val anchor = LocalBalanceBadgeAnchor.current
    val tabVisible = LocalTabVisible.current

    // 数字首次从 0 滚动到余额；之后余额变化时从当前值平滑过渡（领奖即时可见）。
    // 首次加载后再遇到余额增加时，胶囊整体 punch 弹跳一次作为「到账」强调。
    val amount = remember { Animatable(0f) }
    val punch = remember { Animatable(1f) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(balance) {
        val target = balance ?: return@LaunchedEffect
        if (loaded && target > amount.value + 1e-4) {
            launch {
                punch.animateTo(1.12f, tween(durationMillis = 140, easing = FastOutSlowInEasing))
                punch.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
            }
        }
        loaded = true
        amount.animateTo(
            targetValue = target.toFloat(),
            animationSpec = tween(durationMillis = 1200, delayMillis = 300, easing = FastOutSlowInEasing),
        )
    }

    // 金币：轻微呼吸缩放 + 每 ~4s 翻转一周
    val transition = rememberInfiniteTransition(label = "coin")
    val breathe by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "coinBreathe",
    )
    val flip by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 4000
                0f at 0
                0f at 3200          // 大部分时间静止
                1f at 3900          // ~0.7s 翻转一周
                1f at 4000
            },
        ),
        label = "coinFlip",
    )

    Row(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                // 仅在所在 Tab 前台时上报（隐藏 Tab 被移出屏外缓存，坐标不可用）。
                if (tabVisible) anchor?.bounds = coordinates.boundsInRoot()
            }
            .graphicsLayer {
                scaleX = punch.value
                scaleY = punch.value
            }
            .height(32.dp)
            .clip(RoundedCornerShape(100))
            .background(Color.Black.copy(alpha = 0.4f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_reelperks_dollar),
            contentDescription = null,
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    val s = 1f + breathe * 0.08f
                    scaleX = s
                    scaleY = s
                    rotationY = flip * 360f
                    cameraDistance = 12f * density   // 拉远相机，避免翻转时透视过强
                },
        )
        Spacer(Modifier.width(4.dp))
        // 余额为整额时按整数跳（避免滚动期间出现 $12.47 这种随机分位闪烁）；带分的余额仍逐分滚动。
        // 展示口径保持币种控制器格式化，与 Tasks / Profile 余额一致（巴西下统一 R$）。
        val rolling = if ((balance ?: 0.0) % 1.0 == 0.0) {
            amount.value.toLong().toDouble()
        } else {
            amount.value.toDouble()
        }
        Text(
            text = LocalCurrencyController.current.format(rolling),
            color = CoinGold,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
