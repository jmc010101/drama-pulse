package com.kineticafeel.shortdrama.i18n

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.hasRequestedDramaTranslation
import java.io.File
import java.util.Locale
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DramaLocaleTest {
    @Before fun setUp() {
        val config = listOf(File("src/main/assets/reward/withdrawal_market_config.json"),
            File("app/src/main/assets/reward/withdrawal_market_config.json")).first { it.exists() }
        AppMarket.install(config.readText())
    }
    @After fun tearDown() { AppMarket.install(null) }

    @Test fun shortLanguageTagsGainTheirActualRegion() {
        for ((language, expected) in listOf(AppLanguage.ENGLISH to "en-US", AppLanguage.INDONESIAN to "id-ID",
            AppLanguage.MALAY to "ms-MY", AppLanguage.TURKISH to "tr-TR", AppLanguage.ARABIC to "ar-EG",
            AppLanguage.SPANISH to "es-ES", AppLanguage.JAPANESE to "ja-JP")) {
            assertEquals(expected, language.dramaLocale(AppMarket.fromLanguage(language), Locale.CHINA))
        }
    }

    @Test fun regionalSelectionsAreNotMappedToOtherSupportedRegions() {
        for ((language, expected) in listOf(AppLanguage.ENGLISH_GB to "en-GB", AppLanguage.SPANISH_AR to "es-AR",
            AppLanguage.PORTUGUESE_PT to "pt-PT", AppLanguage.ARABIC_AE to "ar-AE")) {
            assertEquals(expected, language.dramaLocale(AppMarket.fromLanguage(language), Locale.CHINA))
        }
    }

    @Test fun activeDeviceMarketTakesPriorityOverOldSavedLanguageRegion() {
        assertEquals("es-MX", AppLanguage.SPANISH.dramaLocale(AppMarket.fromCountry("MX"), Locale.forLanguageTag("es-MX")))
        assertEquals("en-CA", AppLanguage.ENGLISH.dramaLocale(AppMarket.fromCountry("CA"), Locale.CANADA))
        assertEquals("pt-BR", AppLanguage.PORTUGUESE_PT.dramaLocale(AppMarket.BRAZIL, Locale.forLanguageTag("pt-BR")))
        assertEquals("fr-CA", AppLanguage.FRENCH.dramaLocale(AppMarket.DEFAULT, Locale.CANADA_FRENCH))
    }

    @Test fun fallbackCurrencyMustNotTurnChineseIntoEnglish() {
        assertEquals("zh-CN", AppLanguage.SIMPLIFIED_CHINESE.dramaLocale(AppMarket.DEFAULT, Locale.CHINA))
        assertEquals("en-001", AppLanguage.ENGLISH_DEFAULT.dramaLocale(AppMarket.DEFAULT, Locale.CHINA))
    }

    @Test fun backendTranslationWinsButOtherLanguagesCanUsePackagedCopy() {
        assertTrue(hasRequestedDramaTranslation("id-ID", "id"))
        assertTrue(hasRequestedDramaTranslation("pt-BR", "pt-BR"))
        assertTrue(hasRequestedDramaTranslation("EN_us", "en-GB"))
        assertFalse(hasRequestedDramaTranslation("en-US", "ja-JP"))
        assertFalse(hasRequestedDramaTranslation("zh-CN", "zh-TW"))
        assertFalse(hasRequestedDramaTranslation(null, "pt-BR"))
    }
}
