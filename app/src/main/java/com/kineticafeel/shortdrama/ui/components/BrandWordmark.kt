package com.kineticafeel.shortdrama.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import com.kineticafeel.shortdrama.R

private val RacingSansOne = FontFamily(Font(R.font.racingsansone_regular))

@Composable
internal fun BrandWordmark(fontSize: TextUnit) {
    val prefix = stringResource(R.string.brand_prefix)
    val suffix = stringResource(R.string.brand_suffix)
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = Color(0xFF6F5AF9))) { append(prefix) }
            append(suffix)
        },
        color = Color.White,
        fontFamily = RacingSansOne,
        fontSize = fontSize,
        lineHeight = fontSize,
        softWrap = false,
    )
}
