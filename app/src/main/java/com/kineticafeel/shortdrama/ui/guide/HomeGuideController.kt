package com.kineticafeel.shortdrama.ui.guide

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import com.kineticafeel.shortdrama.data.Drama

/**
 * 首页首次引导的定位请求：由 DiscoverScreen 在滚动停止、第一张卡片完整可见时提交。
 * [cardBounds] 为第一张卡片在窗口根坐标系中的完整边界，供 MainScreen 顶层引导层原位复刻。
 */
data class HomeGuideRequest(
    val drama: Drama,
    val cardBounds: Rect,
    val hintText: String,
    /** 列表可视区域的底边（根坐标），遮罩止于底部导航栏上方。 */
    val contentBottom: Float,
)

/**
 * 首页首次引导的跨层桥：引导层渲染在 MainScreen 顶层（要盖住底部 Tab 栏），
 * MainScreen 在新人奖励流程结束等展示条件满足后才提供控制器，DiscoverScreen 定位后写入 [request]。
 * [dismissed] 置真后本次进程内不再展示
 * （持久化标记见 [GuideStore]，展示即落盘）。
 */
class HomeGuideController(store: GuideStore) {

    /** Discover 提交的定位请求；页内条件不满足（Tab 切走 / 卡片滚出屏等）时为 null。 */
    var request by mutableStateOf<HomeGuideRequest?>(null)

    /** 是否已了结（历史已展示过，或本次已被点击关闭）。 */
    var dismissed by mutableStateOf(store.isHomeGuideShown())
        private set

    fun dismiss() {
        dismissed = true
    }
}

/** 由 MainScreen 在根部提供；金钱功能关闭等无引导场景下为 null。 */
val LocalHomeGuideController = staticCompositionLocalOf<HomeGuideController?> { null }
