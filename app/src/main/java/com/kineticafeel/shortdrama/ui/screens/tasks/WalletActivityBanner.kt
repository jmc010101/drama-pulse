package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import java.util.Locale

private val ActivityDisplayFont = FontFamily(Font(R.font.racingsansone_regular))

internal enum class WalletActivityKind(
    @StringRes val title: Int,
    @StringRes val subtitle: Int,
    @StringRes val action: Int,
    @DrawableRes val art: Int,
) {
    SPIN(R.string.reward_spin_title, R.string.reward_spin_subtitle, R.string.reward_spin_action,
        R.drawable.reward_tasks_spin_art),
    OKSPIN(R.string.reward_okspin_title, R.string.reward_okspin_subtitle, R.string.reward_okspin_action,
        R.drawable.reward_tasks_okspin_art),
}

/** 任务-B 的转盘和互动游戏入口。 */
@Composable
internal fun WalletActivityBanner(
    kind: WalletActivityKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
) {
    val play = kind == WalletActivityKind.OKSPIN
    val locale = Locale.forLanguageTag(LocalAppLanguage.current.contentTag)
    val actionColor = when (kind) {
        WalletActivityKind.SPIN -> listOf(Color(0xFFC45CC5), Color(0xFF791CCD))
        WalletActivityKind.OKSPIN -> listOf(Color(0xFFEED5A2), Color(0xFFFFD374))
    }
    Box(
        modifier.fillMaxWidth()
            .heightIn(min = 94.dp)
            .clip(RoundedCornerShape(12.dp))
            .drawWithCache {
                val background = if (play) {
                    Brush.linearGradient(
                        listOf(Color(0xFF370161), Color(0xFF7C2C9E)),
                        start = Offset(size.width * 0.22f, size.height),
                        end = Offset(size.width * 0.854f, size.height * 0.391f),
                    )
                } else {
                    Brush.linearGradient(
                        listOf(Color(0xFF0B2188), Color(0xFF5D3AA8)),
                        start = Offset(size.width * 0.452f, 0f),
                        end = Offset(size.width * 0.585f, size.height * 0.91f),
                    )
                }
                onDrawBehind { drawRect(background) }
            }
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(Modifier.matchParentSize().padding(end = if (play) 4.dp else 5.dp)) {
            Image(
                painter = painterResource(kind.art),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.align(Alignment.CenterEnd)
                    .fillMaxWidth(if (play) 0.49f else 0.474f)
                    .heightIn(max = if (play) 83.dp else 80.dp)
                    .fillMaxHeight(),
            )
        }
        Column(
            modifier = Modifier.align(Alignment.CenterStart)
                .fillMaxWidth(0.57f)
                .padding(start = 12.dp, top = 8.dp, end = 2.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(kind.title).uppercase(locale),
                color = Color.White,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontFamily = ActivityDisplayFont,
                style = TextStyle(textGeometricTransform = TextGeometricTransform(scaleX = 0.86f)),
            )
            Text(
                stringResource(kind.subtitle),
                color = Color.White,
                fontSize = 13.sp,
                lineHeight = 16.sp,
            )
            Box(Modifier.padding(top = 6.dp)) {
                val actionShape = RoundedCornerShape(6.dp)
                val actionStyle = Modifier.clip(actionShape).background(Brush.verticalGradient(actionColor))
                Text(
                    stringResource(kind.action),
                    color = if (play) Color(0xFF6F4C32) else Color.White,
                    fontSize = 14.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = actionStyle.widthIn(min = if (play) 84.dp else 56.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
                if (showDot) {
                    Box(
                        Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp)
                            .size(9.dp).background(Color(0xFFFF496B), CircleShape),
                    )
                }
            }
        }
    }
}
