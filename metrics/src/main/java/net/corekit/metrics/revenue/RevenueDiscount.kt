package net.corekit.metrics.revenue

import kotlinx.coroutines.runBlocking
import net.corekit.core.utils.ConfigRemoteManager

/** 仅用于追加的收益记录。系数未就绪、缺失或无效时跳过该记录。 */
internal fun discountedRevenue(value: Double, rateKey: String, fallbackRateKey: String? = null): Double? {
    if (!ConfigRemoteManager.isInitialized()) return null
    return runBlocking {
        scaleRevenue(value, rateKey, fallbackRateKey) { key -> ConfigRemoteManager.getString(key, "") }
    }
}

internal suspend fun scaleRevenue(
    value: Double,
    rateKey: String,
    fallbackRateKey: String? = null,
    readRate: suspend (String) -> String?,
): Double? {
    val configuredRate = readRate(rateKey)
    val rateText = if (configuredRate.isNullOrBlank() && fallbackRateKey != null) {
        readRate(fallbackRateKey)
    } else {
        configuredRate
    }
    val rate = rateText?.trim()?.toDoubleOrNull() ?: return null
    return if (rate in 0.0..1.0) value * rate else null
}
