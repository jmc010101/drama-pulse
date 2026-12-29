package com.kineticafeel.shortdrama.ui.screens.player

import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView

private const val SubtitleTextSizeSp = 18f
private const val SubtitleBottomPaddingFraction = 0.27f

internal fun PlayerView.applyShortDramaSubtitleStyle() {
    subtitleView?.apply {
        visibility = View.GONE
        setApplyEmbeddedFontSizes(false)
        setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, SubtitleTextSizeSp)
        setBottomPaddingFraction(SubtitleBottomPaddingFraction)
        setStyle(
            CaptionStyleCompat(
                Color.WHITE,
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                Color.BLACK,
                Typeface.DEFAULT_BOLD,
            )
        )
    }
}
