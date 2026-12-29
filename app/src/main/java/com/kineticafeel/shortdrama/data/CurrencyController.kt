package com.kineticafeel.shortdrama.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.i18n.AppLanguage

/** 金额展示的界面入口，随市场切换；固定汇率和格式化规则统一由 CurrencyFormatter 提供。 */
@Stable
class CurrencyController internal constructor(
    initialLanguage: AppLanguage,
    private val marketProvider: (AppLanguage) -> AppMarket = AppMarket::fromLanguage,
) {
    var language by mutableStateOf(initialLanguage)
        private set

    val market: AppMarket get() = marketProvider(language)
    val usdRate: Double get() = market.fallbackUsdRate
    private val formatter: CurrencyFormatter get() = CurrencyFormatter(market)

    fun format(amount: Double): String = formatter.format(amount)
    fun formatCompact(amount: Double): String = formatter.formatCompact(amount)
    fun formatFixed(amount: Double): String = formatter.formatFixed(amount)
    fun formatAbbreviated(amount: Double): String = formatter.formatAbbreviated(amount)
    fun formatRegionalAmount(prices: RegionPrices?, base: Double): String =
        formatter.formatRegionalAmount(prices, base)
    fun formatTierAmount(tier: WithdrawTier): String = formatter.formatTierAmount(tier)
    fun formatAbbreviatedTierAmount(prices: RegionPrices?, base: Double): String =
        formatter.formatAbbreviatedTierAmount(prices, base)

    fun updateLanguage(value: AppLanguage) { language = value }
}

val LocalCurrencyController = staticCompositionLocalOf<CurrencyController> {
    error("CurrencyController not provided; wrap content in AppLocaleProvider")
}

@Composable
fun rememberCurrencyController(initialLanguage: AppLanguage): CurrencyController = remember {
    CurrencyController(initialLanguage, marketProvider = AppMarket::current)
}
