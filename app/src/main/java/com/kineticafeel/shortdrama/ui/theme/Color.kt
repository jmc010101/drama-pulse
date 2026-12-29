package com.kineticafeel.shortdrama.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Surfaces
val BackgroundBlack = Color(0xFF110F12)
val DividerGray = Color(0xFF513A37)
val WhiteAlpha10 = Color(0x1AFFFFFF)
val ScrimBlack50 = Color(0x80000000)
val ScrimBlack70 = Color(0xB3000000)

// Text
val TextPrimary = Color(0xFFFFF9F6)
val TextSecondary = Color(0xFFBAAEAE)
val SearchHint = Color(0xFFBAAEAE)

// ReelPerks复刻包1 · Sunset (2100:2722)
val SunsetAccent = Color(0xFFFF853F)
val SunsetMuted = Color(0xFFBAAFB0)
val SunsetAction = Brush.horizontalGradient(listOf(Color(0xFFFF8C27), Color(0xFFFF592B), Color(0xFFF5293B)))
val SunsetPanel = Brush.linearGradient(listOf(Color(0xFF40221B), Color(0xFF21181B)))
val SunsetOutline = Color(0xFF513A37)
val SunsetSecondary = Color(0xFF402C29)
val SunsetSelection = Color(0xFF542C20)
val NewBadge = Brush.horizontalGradient(listOf(Color(0xFFFF9E27), Color(0xFFF55819)))
val HotBadgeStart = Color(0xFFFF6C25)
val HotBadgeEnd = Color(0xFFF1203D)
val RewardAccent = Color(0xFFFF6331)
val RewardSurface = Color(0xFF221E21)

// Accents
val CoinGold = Color(0xFFFFBC45)
val BadgePink = Color(0xFFFF3D68)
val BadgeOrange = Color(0xFFFF873F)

// Withdraw button
val WithdrawGoldStart = Color(0xFFFBE35C)
val WithdrawGoldEnd = Color(0xFFFBDC4C)
val WithdrawText = Color(0xFFF62116)

// Profile / cards
val CardSurface = Color(0xFF241D1E)
val CardBorder = Color(0xFF513A37)
val BalanceGradientStart = Color(0xFF201C1B)
val BalanceGradientEnd = Color(0xFF281C1C)
val ProfileTopTint = Color(0xFF2C1D1D)

// Language bottom sheet
val SheetBg = Color(0xFF221E21)
val SheetRowBg = Color(0xFF332627)
val SheetRowSelectedBg = Color(0xFF542C20)
val LanguageRed = Color(0xFFFF643A)

// Player（播放详情页 / 弹框复用上面的 Sheet 配色）
val PlayerProgress = Color(0xFFFF642D)
val PlayerControl = Color(0xFFFF833E)
val AccentRed = Color(0xFFFF643A)          // Legacy drama selection accent; retained for detail pages.
val ProgressTrack = Color(0x66FFFFFF)      // 进度条未播轨道（白 40%）
val BufferedProgressTrack = Color(0xB3FFFFFF) // 进度条已缓冲、未播放区间（白 70%）
val PlayerScrimTop = Color(0x66000000)     // 顶部压暗遮罩（黑 40%）
val PlayerScrimBottom = Color(0x99000000)  // Bottom mask opacity (black 60%).
val SheetRangeInactive = Color(0xFFBAAEAE) // 剧集分段未选中文字
val EpisodeLockedText = Color(0xFFAE9D9C)  // 锁定（跨级）剧集置灰文字
val FavoriteGold = Color(0xFFFFBC45)

// Controls（开关配色对齐设计稿 1119-553 选中 / 1119-589 未选中）
val SwitchTrackOff = Color(0xFF5A5A5A)     // 开关未选中轨道
val SwitchThumbOff = Color(0xFFDDDDDD)     // 开关未选中滑块（浅灰，非纯白）
