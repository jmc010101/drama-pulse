package com.kineticafeel.shortdrama.i18n

import com.kineticafeel.shortdrama.config.AppMarket
import java.util.Locale

/** Keep the active region; unsupported backend locales are handled by the repository. */
internal fun AppLanguage.dramaLocale(
    market: AppMarket = AppMarket.current(this),
    deviceLocale: Locale = Locale.getDefault(),
): String {
    val content = Locale.forLanguageTag(contentTag)
    val marketLocale = Locale.forLanguageTag(market.currencyLocale)
    val region = when {
        market != AppMarket.DEFAULT && marketLocale.language == content.language -> marketLocale.country
        market == AppMarket.DEFAULT && AppLanguage.fromDeviceLocale(deviceLocale) == this && deviceLocale.country.isNotBlank() -> deviceLocale.country
        else -> Locale.forLanguageTag(tag).country.ifBlank { countryCode.orEmpty() }
    }
    return Locale.Builder().setLocale(content).apply {
        if (region.isNotBlank()) setRegion(region)
    }.build().toLanguageTag()
}

internal fun resolveDramaLocale(tag: String?): String {
    val language = AppLanguage.entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) }
    return language?.dramaLocale()
        ?: tag?.takeIf { it.isNotBlank() }?.let { Locale.forLanguageTag(it.replace('_', '-')).toLanguageTag() }
        ?: AppLanguage.fromDeviceLocale().dramaLocale()
}
