package com.kineticafeel.shortdrama.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import com.kineticafeel.shortdrama.R

/** 个人页可进入的三种列表，各自对应 Room 中的一类数据。 */
enum class DramaListKind(@StringRes val titleRes: Int) {
    History(R.string.profile_history),
    Favorites(R.string.profile_favorites),
    Likes(R.string.profile_likes),
}

/**
 * 全屏 overlay 路由：盖在底部 Tab 框架之上的页面。
 */
sealed interface AppRoute {
    /** 短剧列表详情页（个人页 History / Favorites / Likes）。 */
    data class DramaList(val kind: DramaListKind) : AppRoute

    /**
     * 播放详情页。[startEpisode] 指定起始集（1-based）；为 null 时由
     * [com.kineticafeel.shortdrama.data.PlaybackRepository] 缓存的上次观看集决定。
     */
    data class Player(
        val dramaId: String,
        val startEpisode: Int? = null,
        val source: String = "card",
    ) : AppRoute

    /** 短剧详情页（封面 + 简介 + 剧集 + 猜你喜欢）。由播放页/推荐流点标题进入。 */
    data class DramaDetail(val dramaId: String) : AppRoute

    /** 搜索页（按标题搜索短剧）。由首页搜索框进入。 */
    data class Search(
        val revealOriginX: Float? = null,
        val revealOriginY: Float? = null,
        val source: String = "discover",
    ) : AppRoute

    /** 提现页（档位 + 门槛 + 支付方式）。由 Tasks 余额胶囊 / Profile 余额卡进入。 */
    data object Withdraw : AppRoute

    /** 提现记录页。由提现页右上角「Record」/ 提交成功弹框「Got it」进入。 */
    data class WithdrawRecords(val rewardsFirst: Boolean = false) : AppRoute

    data object CashPool : AppRoute
}

/**
 * 轻量 App 级导航：用于在底部 Tab 框架之上打开/关闭全屏页面。
 * 由 MainScreen 提供实现，任意页面通过 [LocalAppNavigator] 调用。
 */
interface AppNavigator {
    /** 打开短剧列表详情页（History / Favorites / Likes）。 */
    fun openDramaList(kind: DramaListKind)

    /** 打开某部短剧的播放详情页。[startEpisode] 指定起始集（1-based），null 则用缓存集。 */
    fun openPlayer(dramaId: String, startEpisode: Int? = null, source: String = "card")

    /** 打开某部短剧的详情页。 */
    fun openDramaDetail(dramaId: String)

    /** 打开搜索页。 */
    fun openSearch(revealOrigin: Offset? = null, source: String = "discover")

    /** 打开提现页。 */
    fun openWithdraw()

    /** 打开提现记录页。 */
    fun openWithdrawRecords()
    fun openRewardHistory() = openWithdrawRecords()
    fun openCashPool() {}
    fun openInteractiveAd() {}

    /** 返回（关闭当前全屏页）。 */
    fun back()
}

val LocalAppNavigator = staticCompositionLocalOf<AppNavigator> {
    error("LocalAppNavigator 未提供")
}

/** 首页外部刷新信号：数值递增时 Discover 重新拉首屏数据。 */
val LocalHomeRefreshTick = staticCompositionLocalOf { 0 }

/**
 * 是否有全屏 overlay（列表/播放/详情页）盖在 Tab 之上。
 * 「For u」推荐流据此在被盖住时暂停播放，避免后台音轨叠加。
 */
val LocalOverlayVisible = staticCompositionLocalOf { false }

/**
 * 是否有全屏广告正盖在 App 之上。
 * 播放器类页面据此暂停/延后恢复，避免广告展示期间后台视频继续播放。
 */
val LocalFullscreenAdShowing = staticCompositionLocalOf { false }

/**
 * 当前 Tab 页面是否正在前台展示。
 * Tab 常驻缓存后，播放器类页面需要据此在切走时暂停。
 */
val LocalTabVisible = staticCompositionLocalOf { true }
