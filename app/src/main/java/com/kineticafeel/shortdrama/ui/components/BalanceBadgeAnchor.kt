package com.kineticafeel.shortdrama.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect

/**
 * 首页右上角余额胶囊在根窗口中的位置锚点，作为「奖励金额飞向余额」动画的落点。
 *
 * 由 [CoinBalance] 在自己可见（所在 Tab 处于前台）时上报 bounds；隐藏 Tab 会被移出屏外缓存
 * （见 MainScreen.cachedTabPage），此时不上报，保留最后一次可见位置。
 */
@Stable
class BalanceBadgeAnchor {
    var bounds by mutableStateOf<Rect?>(null)
}

/** 由 MainScreen 在根部提供；无金钱功能等场景下为 null（飞行动画走屏幕右上角兜底落点）。 */
val LocalBalanceBadgeAnchor = staticCompositionLocalOf<BalanceBadgeAnchor?> { null }
