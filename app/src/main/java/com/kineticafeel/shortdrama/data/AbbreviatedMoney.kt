package com.kineticafeel.shortdrama.data

import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.abs

/** 小于一千时交回原有精确格式；缩写只用于空间有限的奖励概览。 */
internal fun abbreviatedMoney(amount: Double, currencyCode: String, localeTag: String, symbol: String? = null): String? {
    if (!amount.isFinite() || abs(amount) < 1_000) return null
    val units = listOf(1_000.0 to "K", 1_000_000.0 to "M", 1_000_000_000.0 to "B")
    var index = units.indexOfLast { abs(amount) >= it.first }
    // 999.5K 进位后直接显示 1M，避免出现更长的 1000K。
    if (index < units.lastIndex && abs(amount) / units[index].first >= 999.5) index++
    val (divisor, suffix) = units[index]
    val locale = Locale.forLanguageTag(localeTag)
    val number = NumberFormat.getNumberInstance(locale).apply {
        isGroupingUsed = false
        minimumFractionDigits = 0
        maximumFractionDigits = if (abs(amount) / divisor < 10) 1 else 0
        roundingMode = RoundingMode.HALF_UP
    }.format(amount / divisor)
    return (symbol ?: Currency.getInstance(currencyCode).getSymbol(locale)) + number + suffix
}
