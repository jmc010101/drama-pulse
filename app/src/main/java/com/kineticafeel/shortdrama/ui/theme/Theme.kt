package com.kineticafeel.shortdrama.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = ReelPerksTabActive,
    secondary = PlayerProgressPurple,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    background = BackgroundBlack,
    surface = BackgroundBlack,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
)

@Composable
fun ShortDramaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = Typography,
        content = content,
    )
}
