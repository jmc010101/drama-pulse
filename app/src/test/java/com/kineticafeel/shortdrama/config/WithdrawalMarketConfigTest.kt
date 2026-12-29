package com.kineticafeel.shortdrama.config

import org.junit.Assert.*
import org.junit.Test

class WithdrawalMarketConfigTest {
    private val localCountry = """{"country":"CH","currencyCode":"CHF","currencyLocale":"de-CH","fallbackUsdRate":0.9,"currencySymbol":"CHF","currencyDecimals":2,"paymentChannel":"PayPal","accountFields":["email"]}"""

    @Test
    fun newOrdinaryCountryNeedsOnlyJsonAndCanNeverAcquirePayoutRoute() {
        val config = WithdrawalMarketConfig.parse("""{"localMarkets":[$localCountry]}""")
        val market = config.countries.getValue("ch")
        assertEquals("CHF", market.currencyCode)
        assertEquals(0.9, market.fallbackUsdRate, 0.0)
        assertEquals(listOf("email"), market.accountFields)
        assertFalse(market.supportsSpecialWithdraw)
        assertNull(market.payoutRoute)
    }

    @Test
    fun localJsonCannotEnableRealPayoutOrOverwriteUnitedStates() {
        val injectedRoute = localCountry.replace("\"country\":\"CH\"", "\"country\":\"CH\",\"payoutRoute\":\"UNITED_STATES\"")
        val injectedUs = localCountry.replace("\"CH\"", "\"US\"")
        val config = WithdrawalMarketConfig.parse("""{"localMarkets":[$injectedRoute,$injectedUs]}""")
        assertFalse(config.countries.containsKey("ch"))
        assertEquals(WithdrawalMarketConfig.fallback().countries["us"], config.countries["us"])
    }

    @Test
    fun unknownFieldsOrInvalidRatesFallBackWithoutRemovingSupportedCountries() {
        for (invalid in listOf(
            localCountry.replace("[\"email\"]", "[\"password\"]"),
            localCountry.replace("[\"email\"]", "[\"phone\",\"email\"]"),
            localCountry.replace("0.9", "-1"),
            localCountry.replace("\"CHF\"", "\"INVALID\""),
        )) {
            val config = WithdrawalMarketConfig.parse("""{"localMarkets":[$invalid]}""")
            assertEquals(setOf("us", "br", "id"), config.countries.keys)
            assertEquals("USD", config.defaultMarket.currencyCode)
            assertEquals("PayPal", config.defaultMarket.paymentChannel)
        }
    }

    @Test
    fun realJsonRequiresExistingCountryCurrencyChannelAndRoute() {
        val us = """{"country":"US","currencyCode":"USD","currencyLocale":"en-US","fallbackUsdRate":1,"currencyDecimals":2,"paymentChannel":"tremendous","payoutRoute":"UNITED_STATES"}"""
        val valid = WithdrawalMarketConfig.parse("""{"realMarkets":[$us]}""")
        assertEquals(RealPayoutRoute.UNITED_STATES, valid.countries.getValue("us").payoutRoute)
        for (invalid in listOf(us.replace("USD", "GBP"), us.replace("tremendous", "pix"), us.replace("UNITED_STATES", "BRAZIL"))) {
            val config = WithdrawalMarketConfig.parse("""{"realMarkets":[$invalid]}""")
            assertEquals(WithdrawalMarketConfig.fallback().countries["us"], config.countries["us"])
        }
        val unsupported = WithdrawalMarketConfig.parse("""{"realMarkets":[${us.replace("\"US\"", "\"GB\"")}]}""")
        assertFalse(unsupported.countries.containsKey("gb"))
    }
}
