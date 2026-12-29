package com.kineticafeel.shortdrama.data

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.config.WithdrawTier

/** 页面和后台通知共用；汇率仅来自 withdrawal_market_config.json，不读取缓存或网络。 */
class CurrencyFormatter(val market: AppMarket) {
    val usdRate: Double get() = market.fallbackUsdRate
    private val display: MoneyDisplay = when (market) {
        AppMarket.DEFAULT, AppMarket.UNITED_STATES -> MoneyDisplay.Usd
        AppMarket.BRAZIL -> MoneyDisplay.Brl(usdRate)
        else -> MoneyDisplay.LocalCurrency(market.currencyCode, market.currencyLocale, usdRate,
            market.currencyDecimals, market.currencySymbol)
    }

    fun format(amount: Double): String = display.format(amount)
    fun formatCompact(amount: Double): String = display.formatCompact(amount)
    fun formatFixed(amount: Double): String = display.formatFixed(amount)

    private fun regionalPrice(prices: RegionPrices?): Double? =
        if (market.supportsSpecialWithdraw) prices?.forMarket(market) else null

    /** 档位地区价已经是本币，不再乘汇率；无固定价时换算 USD 基准金额。 */
    fun formatRegionalAmount(prices: RegionPrices?, base: Double): String =
        regionalPrice(prices)?.let(::formatFixed) ?: formatCompact(base)

    fun formatTierAmount(tier: WithdrawTier): String = formatRegionalAmount(tier.prices, tier.amount)

    fun formatAbbreviated(amount: Double): String =
        abbreviate(amount * usdRate) ?: formatCompact(amount)

    fun formatAbbreviatedTierAmount(prices: RegionPrices?, base: Double): String {
        val fixed = regionalPrice(prices) ?: return formatAbbreviated(base)
        return abbreviate(fixed) ?: formatFixed(fixed)
    }

    private fun abbreviate(amount: Double): String? =
        abbreviatedMoney(amount, market.currencyCode, market.currencyLocale, market.currencySymbol)
}
