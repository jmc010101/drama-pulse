package com.kineticafeel.shortdrama.i18n

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.analytics.regionalAnalyticsValues
import java.io.File
import java.util.Locale
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test

class LanguageMenuPolicyTest {
    private fun nativeLocale(country: String): java.util.Locale {
        val language = java.util.Locale.forLanguageTag(AppMarket.fromCountry(country).currencyLocale).language
        return java.util.Locale.Builder().setLanguage(language).setRegion(country.uppercase()).build()
    }
    private fun resolveForNativeDevice(country: String, selected: AppLanguage?) =
        AppMarket.resolve(nativeLocale(country), selected)

    @Before fun loadCountries() {
        val file = listOf(File("src/main/assets/reward/withdrawal_market_config.json"),
            File("app/src/main/assets/reward/withdrawal_market_config.json")).first { it.exists() }
        AppMarket.install(file.readText())
    }
    @After fun resetCountries() { AppMarket.install(null) }

    @Test fun canadianFrenchDefaultsToUsdPaypalAndExplicitChoiceSwitchesWholeMarket() {
        val device = java.util.Locale.forLanguageTag("fr-CA")
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromDeviceLocale(device))
        val initial = AppMarket.resolve(device, null)
        assertEquals(AppMarket.DEFAULT, initial)
        assertEquals("USD", initial.currencyCode)
        assertEquals("PayPal", initial.paymentChannel)
        assertFalse(initial.supportsSpecialWithdraw)
        val options = languageMenuOptions(device)
        assertEquals(AppLanguage.ENGLISH, options.single { it.menuLanguageKey == "en" })
        assertEquals(AppLanguage.PORTUGUESE_BR, options.single { it.menuLanguageKey == "pt" })
        assertEquals("fr", AppMarket.resolve(device, AppLanguage.FRENCH).key)
        assertEquals("us", AppMarket.resolve(device, AppLanguage.ENGLISH).key)
        assertEquals("br", AppMarket.resolve(device, AppLanguage.PORTUGUESE_BR).key)
        assertEquals("id", AppMarket.resolve(device, AppLanguage.INDONESIAN).key)
        assertEquals("United States", AppLanguage.ENGLISH.menuCountryName(device))
    }

    @Test fun realDeviceLocaleMustMatchConfiguredLanguageIncludingAliases() {
        for (tag in listOf("en-CA", "en-ZA", "pt-BR", "id-ID", "in-ID", "he-IL", "iw-IL", "fil-PH", "tl-PH", "zh-Hant-HK")) {
            assertNotEquals(tag, AppMarket.DEFAULT, AppMarket.matchingDeviceMarket(java.util.Locale.forLanguageTag(tag)))
        }
        for (tag in listOf("fr-CA", "en-BR", "fr-US", "zh-Hans-HK", "zh-CN")) {
            assertEquals(tag, AppMarket.DEFAULT, AppMarket.resolve(java.util.Locale.forLanguageTag(tag), null))
        }
    }

    @Test fun indonesianDeviceUsesRupiahAndIndonesiaLabelWithoutManualSelection() {
        val originalLocale = Locale.getDefault()
        try {
            for (tag in listOf("id-ID", "in-ID")) {
                val device = Locale.forLanguageTag(tag)
                Locale.setDefault(device)
                val language = AppLanguage.fromDeviceLocale(device)
                assertEquals(tag, AppLanguage.INDONESIAN, language)
                val market = AppMarket.resolve(device, null)
                assertEquals(tag, AppMarket.INDONESIA, market)
                assertEquals(tag, "IDR", market.currencyCode)
                assertEquals(tag, "Bahasa Indonesia (Indonesia)", language.menuDisplayName())
            }
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test fun indonesianLanguageDoesNotOverrideUnmatchedDeviceCountryUntilSelected() {
        for (tag in listOf("id-US", "in-US", "id")) {
            val device = Locale.forLanguageTag(tag)
            assertEquals(tag, AppLanguage.INDONESIAN, AppLanguage.fromDeviceLocale(device))
            assertEquals(tag, AppMarket.DEFAULT, AppMarket.resolve(device, null))
            assertEquals(tag, AppMarket.INDONESIA, AppMarket.resolve(device, AppLanguage.INDONESIAN))
        }
    }

    @Test fun menuOnlyIncludesCountriesPresentInParsedJson() {
        val minimal = """{"localMarkets":[{"country":"CA","currencyCode":"CAD","currencyLocale":"en-CA","fallbackUsdRate":1.3,"currencyDecimals":2,"paymentChannel":"PayPal","accountFields":["email"]}]}"""
        AppMarket.install(minimal)
        val options = languageMenuOptions(nativeLocale("CA"))
        assertEquals(setOf("CA", "BR", "ID"), options.mapNotNull { it.countryCode }.toSet())
        assertFalse(options.any { it.contentTag == "es" || it.contentTag == "fr" })
        assertTrue(options.contains(AppLanguage.SIMPLIFIED_CHINESE))
        assertEquals(listOf(AppLanguage.ENGLISH_CA), options.filter { it.menuLanguageKey == "en" })
    }

    @Test fun everyDeviceGetsOneEntryPerLanguageWithDeviceThenRealMarketPriority() {
        for (country in listOf("CN", "", "CA", "ZA", "BR", "PT", "MX", "HK")) {
            val options = languageMenuOptions(nativeLocale(country))
            assertEquals(options.size, options.map { it.menuLanguageKey }.distinct().size)
            assertEquals(AppLanguage.entries.map { it.menuLanguageKey }.toSet(), options.map { it.menuLanguageKey }.toSet())
        }
        assertEquals(AppLanguage.ENGLISH, languageMenuOptions(nativeLocale("CN")).single { it.menuLanguageKey == "en" })
        assertEquals(AppLanguage.PORTUGUESE_BR, languageMenuOptions(nativeLocale("CN")).single { it.menuLanguageKey == "pt" })
        assertEquals(AppLanguage.PORTUGUESE_PT, languageMenuOptions(nativeLocale("PT")).single { it.menuLanguageKey == "pt" })
        assertEquals(AppLanguage.SPANISH_MX, languageMenuOptions(nativeLocale("MX")).single { it.menuLanguageKey == "es" })
        assertEquals(AppLanguage.ENGLISH_CA, languageMenuOptions(nativeLocale("CA")).single { it.menuLanguageKey == "en" })
    }

    @Test fun southAfricaAndCanadaCannotSelectUsEnglish() {
        for ((country, english) in listOf("ZA" to AppLanguage.ENGLISH_ZA, "CA" to AppLanguage.ENGLISH_CA)) {
            // Also covers an old installation which previously saved the American English option.
            val options = languageMenuOptions(nativeLocale(country))
            assertEquals(listOf(english), options.filter { it.contentTag == "en" })
            assertEquals(options.size, options.map { it.menuLanguageKey }.distinct().size)
            assertEquals(english.countryName, AppLanguage.ENGLISH.menuCountryName(nativeLocale(country)))
            assertEquals("br", resolveForNativeDevice(country, AppLanguage.PORTUGUESE_BR).key)
            val report = regionalAnalyticsValues(com.kineticafeel.push.PushReportEvents.CLICK, mapOf("push_language" to "en"),
                AppLanguage.ENGLISH, AppMarket.fromCountry(country), nativeLocale(country))
            assertEquals(country.lowercase(), report["app_market"])
            assertEquals(country.lowercase(), report["push_market"])
        }
    }

    @Test fun chineseFallbackCanSelectAllThreeRealMarketsAndReturnToDefault() {
        val options = languageMenuOptions(nativeLocale("CN"))
        assertEquals(setOf("us", "br", "id"), options.map { resolveForNativeDevice("CN", it) }
            .filter { it.supportsSpecialWithdraw }.map { it.key }.toSet())
        assertTrue(options.containsAll(listOf(AppLanguage.ENGLISH, AppLanguage.PORTUGUESE_BR, AppLanguage.INDONESIAN)))
        assertEquals(AppMarket.DEFAULT, resolveForNativeDevice("CN", null))
        assertEquals(AppMarket.DEFAULT, resolveForNativeDevice("CN", AppLanguage.SIMPLIFIED_CHINESE))
        assertEquals(AppMarket.DEFAULT, resolveForNativeDevice("CN", AppLanguage.ENGLISH_DEFAULT))
        assertEquals("ca", resolveForNativeDevice("CN", AppLanguage.ENGLISH_CA).key)
        assertEquals("United States", AppLanguage.ENGLISH.menuCountryName(nativeLocale("CN")))
    }

    @Test fun brazilCanSwitchToUsButCannotSwitchToPortugalPortuguese() {
        val options = languageMenuOptions(nativeLocale("BR"))
        assertEquals(listOf(AppLanguage.PORTUGUESE_BR), options.filter { it.menuLanguageKey == "pt" })
        assertTrue(options.contains(AppLanguage.ENGLISH))
        assertEquals("br", resolveForNativeDevice("BR", AppLanguage.PORTUGUESE_PT).key)
        assertEquals("us", resolveForNativeDevice("BR", AppLanguage.ENGLISH).key)
        assertEquals("United States", AppLanguage.ENGLISH.menuCountryName(nativeLocale("BR")))
        assertEquals("id", resolveForNativeDevice("BR", AppLanguage.INDONESIAN).key)
        assertEquals("fr", resolveForNativeDevice("BR", AppLanguage.FRENCH).key)
        assertEquals("br", resolveForNativeDevice("BR", AppLanguage.PORTUGUESE_BR).key)
        assertEquals("mx", resolveForNativeDevice("MX", AppLanguage.SPANISH).key)
        assertEquals("us", resolveForNativeDevice("MX", AppLanguage.ENGLISH).key)
    }
}
