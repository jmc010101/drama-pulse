package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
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
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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
import com.kineticafeel.shortdrama.ui.components.RewardCoinIcon
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import java.util.Locale

private val ActivityDisplayFont = FontFamily(Font(R.font.racingsansone_regular))

internal enum class WalletActivityKind(
    @StringRes val title: Int,
    @StringRes val subtitle: Int,
    @StringRes val action: Int,
    @DrawableRes val art: Int,
) {
    SPIN(R.string.reward_spin_title, R.string.reward_spin_subtitle, R.string.reward_spin_action,
        R.drawable.sunset_wheel),
    OKSPIN(R.string.reward_okspin_title, R.string.reward_okspin_subtitle, R.string.reward_okspin_action,
        R.drawable.sunset_game),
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
    BoxWithConstraints(
        modifier.fillMaxWidth()
            .heightIn(min = 99.dp)
            .clip(RoundedCornerShape(12.dp))
            .drawWithCache {
                val background = if (play) {
                    Brush.linearGradient(
                        listOf(Color(0xFF59262C), Color(0xFF241D26)),
                        start = Offset(size.width * 0.22f, size.height),
                        end = Offset(size.width * 0.854f, size.height * 0.391f),
                    )
                } else {
                    Brush.linearGradient(
                        listOf(Color(0xFF4A221A), Color(0xFF2B1718)),
                        start = Offset(size.width * 0.452f, 0f),
                        end = Offset(size.width * 0.585f, size.height * 0.91f),
                    )
                }
                onDrawBehind { drawRect(background) }
            }
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        val artScale = minOf(1f, maxWidth / 343.dp)
        if (play) {
            // 手柄素材已包含金币、礼盒和星光。
            Image(
                painter = painterResource(kind.art),
                contentDescription = null,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 5.dp * artScale)
                    .size(143.dp * artScale, 94.dp * artScale),
            )
        } else {
            Box(
                Modifier.align(Alignment.CenterEnd).size(130.dp * artScale, 99.dp * artScale),
                contentAlignment = AbsoluteAlignment.TopLeft,
            ) {
                Image(
                    painterResource(kind.art), null,
                    Modifier.absoluteOffset(18.dp * artScale, 2.dp * artScale).size(96.dp * artScale),
                )
                RewardCoinIcon(Modifier.absoluteOffset(3.dp * artScale, 57.dp * artScale).size(32.dp * artScale))
                RewardCoinIcon(Modifier.absoluteOffset(94.dp * artScale, 54.dp * artScale).size(28.dp * artScale))
                RewardCoinIcon(Modifier.absoluteOffset(y = 12.dp * artScale).size(20.dp * artScale))
            }
        }
        Column(
            modifier = Modifier.align(Alignment.CenterStart)
                .fillMaxWidth(0.57f)
                .padding(start = 12.dp, top = 8.dp, end = 2.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(kind.title),
                color = Color.White,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(textGeometricTransform = TextGeometricTransform(scaleX = 0.86f)),
            )
            Text(
                stringResource(kind.subtitle),
                color = Color.White,
                fontSize = 13.sp,
                lineHeight = 16.sp,
            )
            Box(Modifier.padding(top = 6.dp)) {
                val actionShape = RoundedCornerShape(18.dp)
                val actionStyle = Modifier.clip(actionShape).background(if (play) SolidColor(Color(0xFFFFF4E7)) else SunsetAction)
                Text(
                    stringResource(kind.action),
                    color = if (play) Color(0xFFCB321D) else Color.White,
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
