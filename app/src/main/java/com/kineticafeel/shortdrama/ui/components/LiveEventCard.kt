package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R

private val LiveEventStart = Color(0xFF521B2D)
private val LiveEventEnd = Color(0xFF6B2E1A)
private val LiveEventBorder = Color(0xFFAB7942)
private val LiveEventGold = Color(0xFFFED001)
private val LiveEventBody = Color(0xFFECE5E4)

@Composable
fun LiveEventCard(
    playing: Boolean,
    modifier: Modifier = Modifier,
    tasksStyle: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.horizontalGradient(if (tasksStyle) listOf(Color(0xFF221D27), Color(0xFF221D27)) else listOf(Color(0xFF221F33), Color(0xFF221F33))))
            .border(1.dp, if (tasksStyle) Color(0xFF313131) else Color(0xFF7D69FF), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(
            painter = painterResource(if (tasksStyle) R.drawable.tasks_live else R.drawable.withdraw_event_calendar),
            contentDescription = null,
            modifier = Modifier.size(52.dp),
            contentScale = ContentScale.Fit,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.tasks_live_event_title),
                color = if (tasksStyle) Color(0xFF8F7CFF) else Color(0xFF7059FA),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            LiveEventBodyLine(
                prefix = stringResource(R.string.tasks_live_event_prefix),
                highlight = stringResource(R.string.tasks_live_event_highlight),
                suffix = stringResource(R.string.tasks_live_event_suffix),
                playing = playing,
                highlightColor = if (tasksStyle) Color(0xFF8F7CFF) else LiveEventGold,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveEventBodyLine(
    prefix: String,
    highlight: String,
    suffix: String,
    playing: Boolean,
    highlightColor: Color,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        LiveEventTextPieces(text = prefix)
        AnimatedLiveEventHighlight(text = "$highlight ", playing = playing, color = highlightColor)
        LiveEventTextPieces(text = suffix.trimStart())
    }
}

@Composable
private fun LiveEventTextPieces(text: String) {
    splitLiveEventText(text).forEach { piece ->
        Text(
            text = piece,
            color = LiveEventBody,
            fontSize = 12.sp,
            lineHeight = 15.sp,
        )
    }
}

@Composable
private fun AnimatedLiveEventHighlight(text: String, playing: Boolean, color: Color) {
    val scale = if (playing) {
        val transition = rememberInfiniteTransition(label = "liveEventHighlight")
        val animatedScale by transition.animateFloat(
            initialValue = 1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = 1900
                    1f at 0
                    1f at 520
                    1.14f at 680 using FastOutSlowInEasing
                    0.99f at 820 using FastOutSlowInEasing
                    1.05f at 960 using FastOutSlowInEasing
                    1f at 1120 using FastOutSlowInEasing
                    1f at 1900
                },
                repeatMode = RepeatMode.Restart,
            ),
            label = "liveEventHighlightScale",
        )
        animatedScale
    } else {
        1f
    }
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 15.sp,
        modifier = Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
    )
}

private fun splitLiveEventText(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val pieces = mutableListOf<String>()
    var start = 0
    while (start < text.length) {
        var end = start + 1
        if (text[start].isWhitespace()) {
            while (end < text.length && text[end].isWhitespace()) end++
        } else {
            while (end < text.length && !text[end].isWhitespace()) end++
            while (end < text.length && text[end].isWhitespace()) end++
        }
        pieces += text.substring(start, end)
        start = end
    }
    return pieces
}
