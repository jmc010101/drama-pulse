package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Test

class SplashTaglineConfigTest {

    @Test
    fun taglinesKeepGroupOrderAndLocalizeByLanguage() {
        val config = SplashTaglineConfig(
            taglines = listOf(
                SplashTagline(mapOf("en" to "One", "zh-CN" to "一")),
                SplashTagline(mapOf("en" to "Two", "zh-CN" to "二")),
            ),
        )

        assertEquals("一", config.taglines[0].localized("zh-CN"))
        assertEquals("二", config.taglines[1].localized("zh-CN"))
    }

    @Test
    fun localizedFallsBackToEnglishThenFirstAvailableText() {
        val englishFallback = SplashTagline(mapOf("en" to "Cash out"))
        val firstAvailableFallback = SplashTagline(mapOf("ko" to "출금"))

        assertEquals("Cash out", englishFallback.localized("ja"))
        assertEquals("출금", firstAvailableFallback.localized("ja"))
    }
}
