package com.kineticafeel.shortdrama.ui.screens.player

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.media3.common.text.CueGroup

@Composable
internal fun PlayerSubtitleOverlay(
    text: String,
    modifier: Modifier = Modifier,
) {
    if (text.isBlank()) return

    Text(
        text = text,
        modifier = modifier,
        color = Color.White,
        fontSize = 18.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = androidx.compose.ui.text.TextStyle(
            shadow = Shadow(
                color = Color.Black,
                offset = Offset(0f, 1.5f),
                blurRadius = 4f,
            )
        ),
    )
}

internal fun CueGroup.toSubtitleText(): String =
    cues.joinToString(separator = "\n") { cue ->
        cue.text?.toString()?.trim().orEmpty()
    }.trim()
