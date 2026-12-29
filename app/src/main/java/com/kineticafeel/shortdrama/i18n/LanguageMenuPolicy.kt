package com.kineticafeel.shortdrama.i18n

import com.kineticafeel.shortdrama.config.AppMarket
import java.util.Locale

/** Prefer the configured device country within its language family; selecting another language switches markets. */
internal fun languageMenuOptions(deviceLocale: Locale): List<AppLanguage> {
    val deviceMarket = AppMarket.matchingDeviceMarket(deviceLocale)
    return AppMarket.menuLanguages.groupBy { it.menuLanguageKey }.values.map { variants ->
        variants.firstOrNull {
            deviceMarket != AppMarket.DEFAULT && it.countryCode.equals(deviceLocale.country, ignoreCase = true)
        } ?: variants.firstOrNull { AppMarket.fromLanguage(it).supportsSpecialWithdraw }
            ?: variants.first()
    }
}

internal val AppLanguage.menuLanguageKey: String
    get() = if (contentTag.startsWith("pt-")) "pt" else contentTag

internal fun AppLanguage.menuCountryName(deviceLocale: Locale = Locale.getDefault()): String =
    countryNameForMarket(AppMarket.resolve(deviceLocale, this))

private fun AppLanguage.countryNameForMarket(market: AppMarket): String =
    if (market == AppMarket.DEFAULT) {
        if (countryCode == null) countryName else AppLanguage.ENGLISH_DEFAULT.countryName
    } else Locale.Builder().setRegion(market.key.uppercase(Locale.ROOT)).build()
        .getDisplayCountry(Locale.forLanguageTag(contentTag))

/** Profile shows the active market; menu rows show the destination if selected. */
internal fun AppLanguage.menuDisplayName(): String =
    "$languageName (${countryNameForMarket(AppMarket.current(this))})"
