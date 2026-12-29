package com.kineticafeel.shortdrama.ui.screens.player

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf

/** 播放 / For u 共用清晰度 UI 选项，仅影响菜单选中态，不切实际码率。 */
const val DefaultQualityOption = "720P"
const val DefaultSubtitleEnabled = true

val QualityOptions = listOf("540P", DefaultQualityOption, "1080P")

val LocalQualityState = staticCompositionLocalOf<MutableState<String>> {
    mutableStateOf(DefaultQualityOption)
}

val LocalSubtitleEnabledState = staticCompositionLocalOf<MutableState<Boolean>> {
    mutableStateOf(DefaultSubtitleEnabled)
}
