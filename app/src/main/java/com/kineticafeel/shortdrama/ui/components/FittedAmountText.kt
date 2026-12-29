package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit

/** 长币种金额按可用宽度缩小，避免截掉末位数字而改变用户看到的金额。 */
@Composable
fun FittedAmountText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start,
    fillWidth: Boolean = true,
    brush: Brush? = null,
) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(fontSize = fontSize, fontWeight = fontWeight)
    BoxWithConstraints(modifier) {
        val width = measurer.measure(text, style, softWrap = false).size.width
        val scale = if (width > 0) (constraints.maxWidth.toFloat() / width).coerceAtMost(1f) else 1f
        val fittedStyle = style.copy(fontSize = fontSize * scale)
        Text(
            text = text, color = color,
            style = if (brush == null) fittedStyle else fittedStyle.copy(brush = brush),
            modifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier,
            maxLines = 1, softWrap = false, textAlign = textAlign,
        )
    }
}
