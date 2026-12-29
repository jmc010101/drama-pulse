package com.kineticafeel.shortdrama.ui.theme

import androidx.compose.ui.graphics.Color

// Surfaces
val BackgroundBlack = Color(0xFF000A18)
val DividerGray = Color(0xFF262626)
val WhiteAlpha10 = Color(0x1AFFFFFF)
val ScrimBlack50 = Color(0x80000000)
val ScrimBlack70 = Color(0xB3000000)

// Text
val TextPrimary = Color(0xFFEAEAEA)
val TextSecondary = Color(0xFFA1A1A1)
val SearchHint = Color(0xFF999999)

// Tab bar
val TabActive = Color(0xFFE9E9E9)
val TabInactive = Color(0xFFBFBFBF)

// Reel Perks design canvas 7067:106 (home frame 7067:107).
val ReelPerksTabActive = Color(0xFF7059FA)
val ReelPerksTabInactive = Color(0xFF999999)
val ReelPerksNewBadge = Color(0xFF6F5AF9)
val ReelPerksHotBadgeStart = Color(0xFFE12C65)
val ReelPerksHotBadgeEnd = Color(0xFFE96A42)
val ReelPerksRewardPurple = Color(0xFF644CFF)
val ReelPerksRewardCardTint = Color(0xFFD7D5FF)

// Accents
val CoinGold = Color(0xFFFED001)
val BadgePink = Color(0xFFFF3D68)
val BadgeOrange = Color(0xFFFF873F)

// Withdraw button
val WithdrawGoldStart = Color(0xFFFBE35C)
val WithdrawGoldEnd = Color(0xFFFBDC4C)
val WithdrawText = Color(0xFFF62116)

// Profile / cards
val CardSurface = Color(0xFF211C1B)
val CardBorder = Color(0xFF464140)
val BalanceGradientStart = Color(0xFF201C1B)
val BalanceGradientEnd = Color(0xFF281C1C)
val ProfileTopTint = Color(0xFF2C1D1D)

// Language bottom sheet
val SheetBg = Color(0xFF1E1E20)
val SheetRowBg = Color(0xFF272729)
val SheetRowSelectedBg = Color(0xFF221F33) // Purple-tinted selection surface.
val LanguageRed = Color(0xFFE22648)

// Player（播放详情页 / 弹框复用上面的 Sheet 配色）
// Reel Perks player canvas 7067:1464: violet progress and interaction color.
val PlayerProgressPurple = Color(0xFF7D69FF)
val PlayerControlPurple = Color(0xFF6F5AF9)
val AccentRed = Color(0xFFE22648)          // Legacy drama selection accent; retained for detail pages.
val ProgressTrack = Color(0x66FFFFFF)      // 进度条未播轨道（白 40%）
val BufferedProgressTrack = Color(0xB3FFFFFF) // 进度条已缓冲、未播放区间（白 70%）
val PlayerScrimTop = Color(0x66000000)     // 顶部压暗遮罩（黑 40%）
val PlayerScrimBottom = Color(0x99000000)  // Bottom mask opacity (black 60%, Figma 7067:1469).
val SheetRangeInactive = Color(0xFF999999) // 剧集分段未选中文字
val EpisodeLockedText = Color(0xFF5A5A5C)  // 锁定（跨级）剧集置灰文字
val FavoriteGold = Color(0xFFFED001)       // Favorite selected icon remains gold; player label is violet.

// Controls（开关配色对齐设计稿 1119-553 选中 / 1119-589 未选中）
val SwitchTrackOff = Color(0xFF5A5A5A)     // 开关未选中轨道
val SwitchThumbOff = Color(0xFFDDDDDD)     // 开关未选中滑块（浅灰，非纯白）
