package com.kineticafeel.shortdrama.ui.components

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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ui.navigation.TabDestination
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.SunsetAccent
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetMuted

/** 底栏跟随渠道的标签顺序，广告及手势区域保持独立。 */
@Composable
fun BottomBar(
    tabs: List<TabDestination>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    nativeAdEnabled: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF251D1F), BackgroundBlack)))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                BottomBarItem(
                    tab = tab,
                    selected = tab.key == selectedKey,
                    onClick = { onSelect(tab.key) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // Tab 行下方、系统导航栏之上常驻的原生广告条。无填充时 0 高度、不占位；
        // navigationBarsPadding 从 tab 行下移到这里，让广告落在 tab 与手势条之间。
        NativeAdBar(
            position = AdPositions.MAIN_NATIVE,
            modifier = Modifier.navigationBarsPadding(),
            enabled = nativeAdEnabled,
        )
    }
}

@Composable
private fun BottomBarItem(
    tab: TabDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) SunsetAccent else SunsetMuted
    val interaction = remember { MutableInteractionSource() }
    // JSON 配了 title 则用其覆盖，否则用国际化默认文案
    val label = tab.labelOverride ?: stringResource(tab.labelRes)
    val icon = if (selected) {
        tab.selectedIcon ?: tab.icon
    } else {
        tab.unselectedIcon ?: tab.icon
    }
    val useIntrinsicIconColor = (selected && tab.selectedIcon != null) || (!selected && tab.unselectedIcon != null)

    // 选中强调动画（仅 animateOnSelect 的 Tab，如金钱 Tasks）：
    //  · 选中瞬间弹性冒头（scale 0.7→1，带回弹）；
    //  · 选中后常驻轻微左右摆动，像金币在欢呼，幅度克制不抢焦。
    val animateIcon = selected && tab.animateOnSelect
    val pop = remember { Animatable(1f) }
    LaunchedEffect(animateIcon) {
        if (animateIcon) {
            pop.snapTo(0.7f)
            pop.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
            )
        } else {
            pop.snapTo(1f)
        }
    }
    val wiggleTransition = rememberInfiniteTransition(label = "tabIconWiggle")
    val wiggle by wiggleTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "tabIconWiggleValue",
    )

    Column(
        modifier = modifier
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // 统一的图标槽：固定高度 + 居中，保证不同尺寸/宽高比的图标都对齐，
        // 各 tab 的文案也因此落在同一条水平线上。
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .width(58.dp)
                .height(30.dp)
                .background(if (selected) SunsetAction else SolidColor(Color.Transparent), CircleShape, alpha = 0.17f)
                .graphicsLayer {
                    val s = pop.value
                    scaleX = s
                    scaleY = s
                    // animateIcon 为 false 时短路、不订阅 wiggle，未选中 Tab 不会随动画重绘。
                    rotationZ = if (animateIcon) wiggle * 6f else 0f
                },
            contentAlignment = Alignment.Center,
        ) {
            val painter = painterResource(icon)
            val ratio = with(painter.intrinsicSize) {
                if (height > 0f) width / height else 1f
            }
            if (tab.tintable) {
                Icon(
                    painter = painter,
                    contentDescription = label,
                    tint = if (useIntrinsicIconColor) Color.Unspecified else tint,
                    modifier = Modifier
                        .height(22.dp)
                        .aspectRatio(ratio),
                )
            } else {
                // 专用状态切图保持原色和透明度，不再次变暗；无专用切图时才用透明度区分。
                Image(
                    painter = painter,
                    contentDescription = label,
                    modifier = Modifier
                        .height(22.dp)
                        .aspectRatio(ratio)
                        .alpha(if (selected || useIntrinsicIconColor) 1f else 0.5f),
                )
            }
        }
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}
