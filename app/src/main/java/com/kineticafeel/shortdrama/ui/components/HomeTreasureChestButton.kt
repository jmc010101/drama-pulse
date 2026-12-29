package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.theme.SunsetAction

@Composable
fun HomeTreasureChestButton(
    state: HomeTreasureChestState,
    scrollState: ScrollableState,
    onClaim: () -> Unit,
    modifier: Modifier = Modifier,
    homeStyle: Boolean = false,
) {
    if (!state.isVisible) return

    val density = LocalDensity.current
    val chestWidth = if (homeStyle) 78.dp else 79.dp
    val hidden = scrollState.isScrollInProgress
    val hideOffset by animateDpAsState(
        targetValue = if (hidden) chestWidth else 0.dp,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "treasureHideOffset",
    )
    val hideAlpha by animateFloatAsState(
        targetValue = if (hidden) 0f else 1f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "treasureHideAlpha",
    )
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .width(chestWidth)
            .graphicsLayer {
                translationX = with(density) { hideOffset.toPx() }
                alpha = hideAlpha
            }
            .clickable(
                enabled = state.isReady,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClaim,
        ),
        contentAlignment = Alignment.Center,
    ) {
        val label = if (state.isReady) stringResource(R.string.treasure_claim) else "${state.remainingSeconds}s"
        if (homeStyle) {
            HomeChestContent(state.remainingDraws, label)
        } else {
            TasksChestContent(state.remainingDraws, label)
        }
    }
}

/** 首页用右上次数角标，任务页保留独立的剩余次数文案。 */
@Composable
private fun HomeChestContent(drawsLeft: Int, label: String) {
    val drawsLabel = stringResource(R.string.treasure_draws_left, drawsLeft)
    Box(Modifier.size(72.dp, 86.dp)) {
        AnimatedChestImage(
            width = 67.dp, height = 67.dp,
            rotationDegrees = 3f, bobDistance = 1.dp,
            modifier = Modifier.offset(x = 2.dp, y = 4.dp),
        )
        Box(
            Modifier.offset(x = 8.dp, y = 59.dp).size(56.dp, 22.dp)
                .shadow(3.dp, CircleShape, spotColor = Color(0x8C3C0603))
                .background(Brush.verticalGradient(listOf(Color(0xFFFF5B1C), Color(0xFFC61B18))), CircleShape)
                .border(1.2.dp, Color(0xFFFFCF6D), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            FittedAmountText(label, Color(0xFFFFF6D3), 12.sp, FontWeight.Black,
                Modifier.padding(horizontal = 4.dp), TextAlign.Center)
        }
        Box(
            Modifier.offset(x = 46.dp).size(25.dp, 19.dp)
                .shadow(2.dp, CircleShape, spotColor = Color(0x47580A02))
                .background(Color(0xFFF83428), CircleShape)
                .border(1.2.dp, Color(0xFFFFF1B3), CircleShape)
                .semantics { contentDescription = drawsLabel },
            contentAlignment = Alignment.Center,
        ) {
            FittedAmountText(drawsLeft.toString(), Color.White, 11.5.sp, FontWeight.Black,
                Modifier.padding(horizontal = 3.dp), TextAlign.Center)
        }
    }
}

/** 任务页两条胶囊搭接 2dp，底边由 TasksScreen 的悬浮入口定位。 */
@Composable
private fun TasksChestContent(drawsLeft: Int, label: String) {
    Box(Modifier.size(79.dp, 87.dp)) {
        AnimatedChestImage(
            width = 62.dp, height = 60.dp,
            rotationDegrees = 3f, bobDistance = 1.dp,
            modifier = Modifier.offset(x = 8.dp),
        )
        Box(
            Modifier.offset(y = 49.dp).size(79.dp, 20.dp)
                .background(Color(0xFF581D14), CircleShape)
                .border(0.9.dp, Color(0xE3FFB04B), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            FittedAmountText(
                text = stringResource(R.string.treasure_draws_left, drawsLeft),
                color = Color(0xFFFFE2A1),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp),
                textAlign = TextAlign.Center,
            )
        }
        Box(
            Modifier.offset(x = 13.dp, y = 67.dp).size(53.dp, 20.dp)
                .background(SunsetAction, CircleShape)
                .border(0.8.dp, Color(0xD9FFDA93), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            FittedAmountText(
                text = label,
                color = Color.White,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AnimatedChestImage(
    width: Dp,
    height: Dp,
    rotationDegrees: Float,
    bobDistance: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val loop = rememberInfiniteTransition(label = "treasureChestLoop")
    val bob by loop.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "treasureBob",
    )
    val wiggle by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 3200
                0f at 0
                0f at 2050
                1f at 2190
                -0.75f at 2340
                0.45f at 2490
                -0.2f at 2640
                0f at 2800
                0f at 3200
            },
        ),
        label = "treasureWiggle",
    )

    Image(
        painter = painterResource(R.drawable.reward_coin_chest),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(width = width, height = height)
            .graphicsLayer {
                translationY = bob * with(density) { bobDistance.toPx() }
                rotationZ = wiggle * rotationDegrees
                transformOrigin = TransformOrigin(0.5f, 0.85f)
            },
    )
}
