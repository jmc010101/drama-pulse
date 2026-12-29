package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.config.WithdrawConfigLoader
import com.kineticafeel.shortdrama.data.CurrencyController
import com.kineticafeel.shortdrama.i18n.AppLanguage
import org.junit.Assert.*
import org.junit.Test

class LocalWithdrawalProfileTest {
    private fun nativeLocale(country: String): java.util.Locale {
        val language = java.util.Locale.forLanguageTag(AppMarket.fromCountry(country).currencyLocale).language
        return java.util.Locale.Builder().setLanguage(language).setRegion(country.uppercase()).build()
    }
    private fun resolveForNativeDevice(country: String, selected: AppLanguage?) =
        AppMarket.resolve(nativeLocale(country), selected)

    @org.junit.Before
    fun loadBundledCountries() {
        fun read(name: String) = listOf(java.io.File("src/main/assets/reward/$name"), java.io.File("app/src/main/assets/reward/$name")).first { it.exists() }.readText()
        AppMarket.install(read("withdrawal_market_config.json"))
    }
    @org.junit.After
    fun resetCountries() { AppMarket.install(null) }

    @Test
    fun manualMarketSwitchRestoresSpecialTiersOnChineseSystemCountry() {
        val raw = listOf(java.io.File("src/main/assets/reward/withdraw_config.json"),
            java.io.File("app/src/main/assets/reward/withdraw_config.json")).first { it.exists() }.readText()
        for ((language, expected) in listOf(AppLanguage.ENGLISH to AppMarket.UNITED_STATES,
            AppLanguage.PORTUGUESE_BR to AppMarket.BRAZIL, AppLanguage.INDONESIAN to AppMarket.INDONESIA)) {
            val market = resolveForNativeDevice("CN", language)
            assertEquals(expected, market)
            assertTrue(market.supportsSpecialWithdraw)
            val tiers = WithdrawConfigLoader.parseOrNull(raw, language, market = market)!!.tiers.filter { it.isSpecial }
            assertEquals(2, tiers.size)
            assertEquals(if (language == AppLanguage.ENGLISH) listOf(1.0, 3.0) else listOf(0.1, 0.3), tiers.map { it.amount })
        }
        assertEquals(AppMarket.DEFAULT, resolveForNativeDevice("CN", AppLanguage.SIMPLIFIED_CHINESE))
        assertFalse(resolveForNativeDevice("CN", AppLanguage.JAPANESE).supportsSpecialWithdraw)
        assertEquals(AppMarket.fromCountry("GB"), resolveForNativeDevice("GB", null))
        assertEquals(AppMarket.fromCountry("CA"), resolveForNativeDevice("CA", null))
    }

    @Test
    fun sameLanguageFamiliesStayInDeviceCountryAndOtherLanguagesSwitchMarkets() {
        for (country in AppMarket.entries.filter { it != AppMarket.DEFAULT }) {
            val native = AppLanguage.entries.first { it.countryCode.equals(country.key, ignoreCase = true) }
            fun family(language: AppLanguage) = if (language.contentTag.startsWith("pt-")) "pt" else language.contentTag
            for (language in AppLanguage.entries) {
                val expected = if (family(native) == family(language)) country else AppMarket.fromLanguage(language)
                assertEquals("${country.key}/${language.tag}", expected, resolveForNativeDevice(country.key, language))
            }
        }
    }

    @Test
    fun menuCoversEveryConfiguredCountryWithoutDuplicateCountrySelections() {
        val options = AppLanguage.entries.filter { it.countryCode != null }
        assertEquals(AppMarket.entries.filter { it != AppMarket.DEFAULT }.map { it.key.uppercase() }.toSet(),
            options.map { it.countryCode }.toSet())
        assertEquals(50, options.size)
        assertEquals(AppLanguage.entries.size, AppLanguage.entries.map { it.tag }.distinct().size)
        options.forEach { option ->
            val restored = AppLanguage.fromTag(option.tag)
            assertEquals(option, restored)
            assertEquals(option.countryCode!!.lowercase(), resolveForNativeDevice("CN", restored).key)
        }
    }

    @Test
    fun canadianEnglishKeepsCadAndPaypalAcrossSelectionAndRestore() {
        val automatic = AppLanguage.fromDeviceLocale(java.util.Locale.forLanguageTag("en-CA"))
        assertEquals(AppLanguage.ENGLISH_CA, automatic)
        assertEquals("ca", resolveForNativeDevice("CA", null).key)
        val prefs = FakeSharedPreferences()
        val currency = CurrencyController(AppLanguage.ENGLISH,
            marketProvider = { resolveForNativeDevice("CA", it) })
        currency.updateLanguage(automatic)
        assertEquals("CAD", currency.market.currencyCode)
        assertEquals("PayPal", currency.market.paymentChannel)
        assertFalse(currency.market.supportsSpecialWithdraw)
        prefs.edit().putString("app_language", automatic.tag).apply()
        val restored = AppLanguage.fromTag(prefs.getString("app_language", null))
        assertEquals("ca", resolveForNativeDevice("CA", restored).key)
        assertEquals("us", resolveForNativeDevice("US", restored).key)
        currency.updateLanguage(AppLanguage.ENGLISH)
        assertEquals("ca", currency.market.key)
        assertFalse(currency.market.supportsSpecialWithdraw)
        currency.updateLanguage(AppLanguage.ENGLISH_DEFAULT)
        assertEquals("ca", currency.market.key)
        assertFalse(currency.market.supportsSpecialWithdraw)
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.PORTUGUESE_BR, AppLanguage.fromTag("pt-BR"))
        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromTag("id"))
    }

    @Test
    fun manualLanguageSwitchUpdatesCurrencyWithoutRecreatingController() {
        val currency = CurrencyController(AppLanguage.ENGLISH,
            marketProvider = { selected -> resolveForNativeDevice("CN", selected) })
        assertEquals("$1.00", currency.format(1.0))
        currency.updateLanguage(AppLanguage.INDONESIAN)
        assertEquals(AppMarket.INDONESIA, currency.market)
        assertTrue(currency.format(1.0).contains("Rp"))
        currency.updateLanguage(AppLanguage.PORTUGUESE_BR)
        assertEquals(AppMarket.BRAZIL, currency.market)
        assertTrue(currency.format(1.0).contains("R$"))
        currency.updateLanguage(AppLanguage.ENGLISH)
        assertEquals("$1.00", currency.format(1.0))
    }

    @Test
    fun onlyThreeCountriesCanUseRealPayoutRegardlessOfTheirLanguage() {
        val real = setOf("us", "br", "id")
        AppMarket.entries.forEach { market ->
            assertEquals(market.key, market.key in real, market.supportsSpecialWithdraw)
            assertEquals(market, AppMarket.fromCountry(market.key.uppercase()))
        }
        assertFalse(AppMarket.fromCountry("GB").supportsSpecialWithdraw)
        assertFalse(AppMarket.fromCountry("PT").supportsSpecialWithdraw)
        assertEquals(AppMarket.DEFAULT, AppMarket.fromCountry("CN"))
        assertEquals(AppMarket.DEFAULT, AppMarket.fromCountry(null))
    }

    @Test
    fun tableHas47OrdinaryCountriesAndOnlyNetherlandsNeedsTwoInputs() {
        val ordinary = AppMarket.entries.filter { !it.supportsSpecialWithdraw && it != AppMarket.DEFAULT }
        assertEquals(47, ordinary.size)
        ordinary.forEach { market ->
            val fields = market.localWithdrawalProfile().fields
            assertEquals(market.key, if (market == AppMarket.fromCountry("NL")) 2 else 1, fields.size)
        }
        assertEquals(listOf(LocalAccountField.BANK_ACCOUNT, LocalAccountField.BANK_NAME), AppMarket.fromCountry("NL").localWithdrawalProfile().fields)
        assertEquals(listOf(LocalAccountField.UPI), AppMarket.fromCountry("IN").localWithdrawalProfile().fields)
        assertEquals(listOf(LocalAccountField.ACCOUNT_ID), AppMarket.fromCountry("TR").localWithdrawalProfile().fields)
    }

    @Test
    fun bankFieldsPersistAndCannotBeReusedInAnotherCountry() {
        val prefs = FakeSharedPreferences()
        val account = PaymentAccount("NL123", PixKeyType.PHONE, "NL123", "CashDrama Dev",
            method = WithdrawPaymentMethod.LOCAL, marketKey = "nl", bankName = "Example Bank")
        PaymentAccountStore(prefs).bind(account)
        val restored = PaymentAccountStore(prefs).account.value!!
        assertEquals(account, restored)
        assertTrue(restored.matchesMarket(AppMarket.fromCountry("NL")))
        assertFalse(restored.matchesMarket(AppMarket.fromCountry("GB")))
        assertFalse(restored.matchesMarket(AppMarket.UNITED_STATES))
        assertFalse(localAccountFieldsValid(AppMarket.fromCountry("NL").localWithdrawalProfile(), "NL123", ""))
        assertTrue(localAccountFieldsValid(AppMarket.fromCountry("NL").localWithdrawalProfile(), "NL123", "Example Bank"))
    }

    @Test
    fun localAmountsUseConfiguredFixedRateAcrossLanguageChangesAndRestart() {
        val market = AppMarket.fromCountry("MX")
        val currency = CurrencyController(AppLanguage.ENGLISH, marketProvider = { market })
        assertEquals(16.89222114, currency.usdRate, 0.0)
        assertTrue(currency.formatRegionalAmount(RegionPrices(100.0, 516.0, mapOf("mx" to 1.0)), 100.0).contains("1,689.22"))
        currency.updateLanguage(AppLanguage.PORTUGUESE_BR)
        assertEquals(market, currency.market)
        assertTrue(currency.format(1.0).contains("16.89"))
        val restarted = CurrencyController(AppLanguage.ENGLISH, marketProvider = { market })
        assertEquals(currency.usdRate, restarted.usdRate, 0.0)
    }

    @Test
    fun countryOverridesLanguageWhenParsingWithdrawalAmounts() {
        val raw = """{"tiers":[{"id":"tier_01","amount":{"us":0.1,"br":0.5},"baseAmountOverrideByRegion":{"us":1},"threshold":{"watch":8},"thresholdByRegion":{"us":{"watch":18}},"payout":{}}]}"""
        val british = WithdrawConfigLoader.parseOrNull(raw, AppLanguage.ENGLISH, market = AppMarket.fromCountry("GB"))!!.tiers.single()
        val american = WithdrawConfigLoader.parseOrNull(raw, AppLanguage.JAPANESE, market = AppMarket.UNITED_STATES)!!.tiers.single()
        assertEquals(0.1, british.amount, 0.0)
        assertEquals(8, british.threshold.watch)
        assertEquals(1.0, american.amount, 0.0)
        assertEquals(18, american.threshold.watch)
    }
}
