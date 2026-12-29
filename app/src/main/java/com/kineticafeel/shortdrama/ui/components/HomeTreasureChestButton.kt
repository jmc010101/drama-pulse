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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R

private val TreasureChestSize = 78.dp

private val TreasureButtonStart = Color(0xFFBB93FF)
private val TreasureButtonEnd = Color(0xFF8A6BFD)
private val TreasureDrawsText = Color.White
private val TreasureDrawsShadow = Color(0xFF5B34A9)

@Composable
fun HomeTreasureChestButton(
    state: HomeTreasureChestState,
    scrollState: ScrollableState,
    onClaim: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.isVisible) return

    val density = LocalDensity.current
    val hidden = scrollState.isScrollInProgress
    val hideOffset by animateDpAsState(
        targetValue = if (hidden) TreasureChestSize else 0.dp,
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
            .width(TreasureChestSize)
            .heightIn(min = TreasureChestSize)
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
        CountdownTreasureChestContent(
            drawsLeft = state.remainingDraws,
            label = if (state.isReady) stringResource(R.string.treasure_claim) else "${state.remainingSeconds}s",
        )
    }
}

@Composable
private fun CountdownTreasureChestContent(
    drawsLeft: Int,
    label: String,
) {
    val drawsLabel = stringResource(R.string.treasure_draws_left, drawsLeft)

    Box(Modifier.width(TreasureChestSize)) {
        Box(Modifier.align(Alignment.TopCenter).size(TreasureChestSize).clip(CircleShape)) {
            Image(
                painter = painterResource(R.drawable.reward_treasure_chest_ring),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
            )
            AnimatedChestImage(
                width = 73.dp,
                height = 69.dp,
                modifier = Modifier.align(Alignment.TopCenter).offset(y = (-3).dp),
                rotationDegrees = 3f,
                bobDistance = 1.dp,
            )
        }
        ProvideTextStyle(TextStyle(lineHeight = 11.sp, platformStyle = PlatformTextStyle(includeFontPadding = false))) {
            Column(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 44.dp, bottom = 1.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DrawsLeftText(drawsLabel, modifier = Modifier.width(72.dp))
                TreasurePill(modifier = Modifier.width(62.dp).heightIn(min = 19.dp)) {
                    FittedAmountText(
                        text = label,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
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
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(width = width, height = height)
            .graphicsLayer {
                translationY = bob * with(density) { bobDistance.toPx() }
                rotationZ = wiggle * rotationDegrees
                transformOrigin = TransformOrigin(0.5f, 0.85f)
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                // Keep the label legible where it overlaps the bottom of the chest.
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.White,
                            0.72f to Color.White,
                            0.96f to Color.Transparent,
                        ),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    )
}

@Composable
private fun DrawsLeftText(
    text: String,
    modifier: Modifier = Modifier,
) {
    ProvideTextStyle(
        LocalTextStyle.current.copy(
            shadow = Shadow(
                color = TreasureDrawsShadow,
                offset = Offset(0.3f, 0.6f),
                blurRadius = 0.8f,
            ),
        ),
    ) {
        FittedAmountText(
            text = text,
            color = TreasureDrawsText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = modifier,
        )
    }
}

@Composable
private fun TreasurePill(
    modifier: Modifier = Modifier,
    borderWidth: Dp = 1.dp,
    content: @Composable () -> Unit,
) {
    val loop = rememberInfiniteTransition(label = "treasurePillLoop")
    val shine by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 2800
                0f at 0
                0f at 1200
                1f at 2200
                1f at 2800
            },
        ),
        label = "treasurePillShine",
    )

    Box(
        modifier = modifier
            .shadow(
                elevation = 7.dp,
                shape = RoundedCornerShape(100),
                ambientColor = TreasureButtonStart,
                spotColor = TreasureButtonStart,
            )
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val band = size.width * 0.55f
                val x = -band + shine * (size.width + band)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.62f),
                            Color.Transparent,
                        ),
                        start = Offset(x, 0f),
                        end = Offset(x + band, size.height),
                    ),
                    blendMode = BlendMode.SrcAtop,
                )
            }
            .background(
                Brush.horizontalGradient(listOf(TreasureButtonStart, TreasureButtonEnd)),
                RoundedCornerShape(100),
            )
            .border(borderWidth, Color.White, RoundedCornerShape(100)),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
