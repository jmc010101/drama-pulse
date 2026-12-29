package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.MoneyDisplay
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.data.CurrencyController
import com.kineticafeel.shortdrama.data.CurrencyFormatter
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecord
import kotlin.math.roundToLong

/**
 * 提现档位金额的统一展示口径：优先使用配置里的地区固定价，配置缺失时才换算基准金额。
 */
internal fun CurrencyController.formatTierAmount(prices: RegionPrices?, base: Double): String =
    formatRegionalAmount(prices, base)

/**
 * 优先展示提交时的币种和金额快照。旧记录按收款方式及档位兼容，禁止套用当前语言币种。
 * 缺少历史档位价格时显示已存的 USD 基准金额，不猜测历史汇率。
 */
internal fun CurrencyController.formatWithdrawalRecordAmount(
    record: WithdrawalRecord,
    tiers: List<WithdrawTier>,
): String {
    val originalMarket = AppMarket.entries.firstOrNull { it.currencyCode == record.originalCurrencyCode }
    if (originalMarket != null && record.originalAmount != null) {
        return CurrencyFormatter(originalMarket).formatFixed(record.originalAmount)
    }
    val legacyMarket = when (record.method.trim().lowercase(java.util.Locale.ROOT)) {
        "pix" -> AppMarket.BRAZIL
        "dana", "ovo", "shopeepay", "dana / ovo / shopeepay", "indonesia_wallet" -> AppMarket.INDONESIA
        "paypal" -> AppMarket.DEFAULT
        "email", "tremendous" -> AppMarket.UNITED_STATES
        else -> null
    }
    val tierId = record.tierId?.takeIf { it.isNotBlank() }
    val tier = if (tierId != null) {
        tiers.firstOrNull { it.id == tierId }
    } else {
        tiers
            .filter { it.amount.toCents() == record.amount.toCents() }
            .singleOrNull()
    }

    val legacyAmount = legacyMarket?.let { tier?.prices?.forMarket(it) }
    return if (legacyMarket != null && legacyAmount != null) {
        CurrencyFormatter(legacyMarket).formatFixed(legacyAmount)
    } else MoneyDisplay.Usd.format(record.amount)
}

private fun Double.toCents(): Long = (this * 100.0).roundToLong()
