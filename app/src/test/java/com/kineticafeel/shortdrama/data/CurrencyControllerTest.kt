package com.kineticafeel.shortdrama.data

import com.kineticafeel.shortdrama.i18n.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * 金额展示（[MoneyDisplay] / [CurrencyController]）单测：
 *  - USD 路径与历史一致（不换算、原有小数风格）；
 *  - BRL 路径按汇率换算 + 取整（≥1 整数、<1 两位）；
 *  - 控制器：固定本地汇率 / 语言切换换币种；
 *  - 设备语言匹配（首启跟随设备）。
 */
class CurrencyControllerTest {

    /* ----------------------------- MoneyDisplay ----------------------------- */

    @Test
    fun usd_isUnchangedFromLegacyBehavior() {
        assertEquals("$999.90", MoneyDisplay.Usd.format(999.90))
        assertEquals("$8.00", MoneyDisplay.Usd.format(8.0))
        assertEquals("$8", MoneyDisplay.Usd.formatCompact(8.0))     // 整额省略小数
        assertEquals("$8.88", MoneyDisplay.Usd.formatCompact(8.88)) // 带分仍两位
    }

    @Test
    fun brl_convertsAndRoundsIntegerForAmountsAtLeastOne() {
        val r = MoneyDisplay.Brl(rate = 5.0).format(100.0) // 100 * 5 = 500
        assertTrue("应含换算后整数 500：$r", r.contains("500"))
        assertTrue("应是雷亚尔符号：$r", r.contains("R$"))
        assertFalse("≥1 取整不应带小数分隔符：$r", r.contains(","))
    }

    @Test
    fun brl_roundsHalfUp() {
        // 0.3 * 5 = 1.5 → 四舍五入到 2
        val r = MoneyDisplay.Brl(rate = 5.0).format(0.3)
        assertTrue("1.5 应进位到 2：$r", r.contains("2"))
        assertFalse("取整不应带小数：$r", r.contains(","))
    }

    @Test
    fun brl_keepsTwoDecimalsForSmallAmounts() {
        // 0.1 * 5 = 0.5 < 1 → 保留两位，避免被抹成 0/1
        val r = MoneyDisplay.Brl(rate = 5.0).format(0.1)
        assertTrue("小额应保留两位 0,50：$r", r.contains("0,50"))
    }

    @Test
    fun brl_realisticRateRoundsTier() {
        val r = MoneyDisplay.Brl(rate = 5.1519).format(100.0) // 515.19 → 515
        assertTrue("应取整到 515：$r", r.contains("515"))
        assertFalse(r.contains(","))
    }

    @Test
    fun controllerUsesFixedRateAcrossLanguageChangesAndRecreation() {
        val c = CurrencyController(AppLanguage.PORTUGUESE_BR)
        assertEquals(5.16, c.usdRate, 0.0)
        assertTrue(c.format(100.0).contains("516"))
        c.updateLanguage(AppLanguage.INDONESIAN)
        assertEquals(16000.0, c.usdRate, 0.0)
        assertTrue(c.format(1.0).contains("16.000"))
        c.updateLanguage(AppLanguage.ENGLISH)
        assertEquals("$100.00", c.format(100.0))
        assertEquals(5.16, CurrencyController(AppLanguage.PORTUGUESE_BR).usdRate, 0.0)
    }

    /* ---------------------------- 设备语言匹配 ---------------------------- */

    @Test
    fun deviceLocaleMapping() {
        assertEquals(AppLanguage.PORTUGUESE_BR, AppLanguage.fromDeviceLocale(Locale("pt", "BR")))
        assertEquals(AppLanguage.PORTUGUESE_PT, AppLanguage.fromDeviceLocale(Locale("pt", "PT")))
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromDeviceLocale(Locale("zh", "CN")))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromDeviceLocale(Locale("zh", "TW")))
        assertEquals(AppLanguage.JAPANESE, AppLanguage.fromDeviceLocale(Locale("ja", "JP")))
        assertEquals(AppLanguage.KOREAN, AppLanguage.fromDeviceLocale(Locale("ko", "KR")))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromDeviceLocale(Locale("en", "US")))
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromDeviceLocale(Locale("fr", "FR")))
    }
}
