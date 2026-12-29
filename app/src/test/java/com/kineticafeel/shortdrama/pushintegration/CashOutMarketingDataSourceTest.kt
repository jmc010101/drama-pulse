package com.kineticafeel.shortdrama.pushintegration

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.WithdrawConfigLoader
import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CashOutMarketingDataSourceTest {
    @Test fun amountsUseFirstTwoConfiguredOrdinaryTiersAndRegionalPrices() {
        val raw = listOf(File("src/main/assets/reward/withdraw_config.json"), File("app/src/main/assets/reward/withdraw_config.json"))
            .first { it.isFile }.readText()
        val config = requireNotNull(WithdrawConfigLoader.parseOrNull(raw, AppLanguage.ENGLISH))
        val tiers = cashOutMarketingTiers(config.tiers.reversed())
        assertEquals(listOf("tier_03", "tier_04"), tiers.map { it.id })
        assertEquals(listOf(100.0, 300.0), tiers.map { it.amount })
        assertEquals("$100", cashOutMarketingAmount(tiers[0], AppMarket.UNITED_STATES))
        assertEquals("$300", cashOutMarketingAmount(tiers[1], AppMarket.UNITED_STATES))
        val br = cashOutMarketingAmount(tiers[0], AppMarket.BRAZIL)
        assertTrue(br, br.contains("516"))
        assertFalse(br, br.contains("9.900"))
        val id = cashOutMarketingAmount(tiers[0], AppMarket.INDONESIA)
        assertTrue(id, id.contains("Rp") && id.contains("1.600.000"))
        assertEquals(emptyList<Any>(), cashOutMarketingTiers(config.tiers.filter { it.isSpecial }))
    }
}
