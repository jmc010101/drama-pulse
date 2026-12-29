package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kineticafeel.shortdrama.ui.theme.PlayerControlPurple
import com.kineticafeel.shortdrama.ui.theme.SwitchThumbOff
import com.kineticafeel.shortdrama.ui.theme.SwitchTrackOff

/**
 * 全局统一开关，按设计稿 1:1 复刻（Material3 Switch 轨道偏高、未选中滑块会缩小，无法对齐，故自绘）：
 * - 轨道 40×20dp 胶囊；选中（1119-553）品牌红 #E22648，未选中（1119-589）灰 #5A5A5A。
 * - 滑块 18dp 圆点，两态等大；选中纯白、未选中浅灰 #DDDDDD。
 * - 滑块水平在 2dp↔20dp 间滑动（对齐 SVG 圆心 cx 11/29、半径 9）。
 *
 * @param onCheckedChange 传 null 表示只读（不响应点击）。
 */
@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    checkedTrackColor: Color = PlayerControlPurple,
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) checkedTrackColor else SwitchTrackOff,
        animationSpec = tween(200),
        label = "switchTrack",
    )
    val thumbColor = if (checked) Color.White else SwitchThumbOff
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        animationSpec = tween(200),
        label = "switchThumb",
    )

    Box(
        modifier = modifier
            .size(width = 40.dp, height = 20.dp)
            .clip(CircleShape)
            .background(trackColor)
            .then(
                if (onCheckedChange != null) {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Switch,
                    ) { onCheckedChange(!checked) }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(18.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}
