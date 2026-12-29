package com.kineticafeel.shortdrama.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import com.kineticafeel.shortdrama.R

@Composable
internal fun BrandWordmark(fontSize: TextUnit) {
    val prefix = stringResource(R.string.brand_prefix)
    val suffix = stringResource(R.string.brand_suffix)
    Text(
        text = prefix + suffix,
        color = Color.White,
        fontWeight = FontWeight.Black,
        fontStyle = FontStyle.Italic,
        fontSize = fontSize,
        lineHeight = fontSize,
        softWrap = false,
    )
}
