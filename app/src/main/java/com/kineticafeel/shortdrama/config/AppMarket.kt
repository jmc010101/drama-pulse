package com.kineticafeel.shortdrama.config

import android.content.Context
import android.content.SharedPreferences
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.appLanguageCode
import com.kineticafeel.shortdrama.i18n.menuLanguageKey
import java.util.Locale

/** Supported payment protocols. JSON cannot introduce a new executable payout route. */
enum class RealPayoutRoute(val countryIso3: String) {
    BRAZIL("BRA"), INDONESIA("IDN"), UNITED_STATES("USA")
}

/** Bundled country profile. Explicit App language selection retains the established market switch. */
data class AppMarket internal constructor(
    val key: String,
    val currencyCode: String,
    val currencyLocale: String,
    /** 本地配置的固定汇率；沿用 JSON 字段名 fallbackUsdRate，不再动态获取。 */
    val fallbackUsdRate: Double,
    val payoutRoute: RealPayoutRoute?,
    val currencySymbol: String? = null,
    val currencyDecimals: Int = 2,
    val paymentChannel: String = "PayPal",
    val accountFields: List<String> = listOf("email"),
) {
    val supportsSpecialWithdraw: Boolean get() = payoutRoute != null

    companion object {
        @Volatile private var config = WithdrawalMarketConfig.fallback()
        @Volatile private var languagePreferences: SharedPreferences? = null

        val DEFAULT: AppMarket get() = config.defaultMarket
        val UNITED_STATES: AppMarket get() = config.countries.getValue("us")
        val BRAZIL: AppMarket get() = config.countries.getValue("br")
        val INDONESIA: AppMarket get() = config.countries.getValue("id")
        val entries: List<AppMarket> get() = listOf(DEFAULT) + config.countries.values

        /** Menu countries come from the parsed JSON; enums only supply supported translations and saved tags. */
        internal val menuLanguages: List<AppLanguage>
            get() = config.countries.values.mapNotNull { market ->
                val primary = Locale.forLanguageTag(market.currencyLocale).appLanguageCode
                AppLanguage.entries.firstOrNull {
                    it.countryCode.equals(market.key, ignoreCase = true) &&
                        Locale.forLanguageTag(it.contentTag).appLanguageCode == primary
                }
            } + listOf(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.ENGLISH_DEFAULT)

        /** Called in Application.attachBaseContext, before currency, rewards and payout initialization. */
        fun initialize(context: Context) {
            languagePreferences = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            fun read(path: String): String? = runCatching {
                context.assets.open(path).bufferedReader().use { it.readText() }
            }.getOrNull()
            install(read(WithdrawalMarketConfig.FILE_NAME))
        }

        internal fun install(json: String?) {
            config = WithdrawalMarketConfig.parse(json)
        }

        fun current(uiLanguage: AppLanguage? = null): AppMarket {
            val storedTag = languagePreferences?.getString("app_language", null)
            val selected = storedTag?.let { tag -> AppLanguage.entries.firstOrNull { it.tag == tag } }
            return resolve(Locale.getDefault(), if (selected != null) uiLanguage ?: selected else null)
        }

        /** Both the real device language and country must match the local configuration. */
        internal fun matchingDeviceMarket(deviceLocale: Locale): AppMarket {
            val candidate = fromCountry(deviceLocale.country)
            if (candidate == DEFAULT) return DEFAULT
            val configured = menuLanguages.firstOrNull { it.countryCode.equals(candidate.key, ignoreCase = true) }
                ?: return DEFAULT
            val deviceLanguage = deviceLocale.appLanguageCode
            if (Locale.forLanguageTag(configured.contentTag).appLanguageCode != deviceLanguage) return DEFAULT
            if (deviceLanguage == "zh" && deviceLocale.script.isNotBlank()) {
                val traditional = configured.contentTag == "zh-TW"
                if ((deviceLocale.script == "Hant") != traditional) return DEFAULT
            }
            return candidate
        }

        /** Pin the matched device language family; explicit choices of other languages switch markets. */
        internal fun resolve(deviceLocale: Locale, selectedLanguage: AppLanguage?): AppMarket {
            val deviceMarket = matchingDeviceMarket(deviceLocale)
            if (selectedLanguage == null) return deviceMarket
            val deviceLanguage = menuLanguages.firstOrNull { it.countryCode.equals(deviceMarket.key, ignoreCase = true) }
            if (deviceMarket != DEFAULT && deviceLanguage?.menuLanguageKey == selectedLanguage.menuLanguageKey) {
                return deviceMarket
            }
            return fromLanguage(selectedLanguage)
        }
        fun fromCountry(countryCode: String?): AppMarket =
            config.countries[countryCode?.trim()?.lowercase(Locale.ROOT)] ?: DEFAULT

        /** Explicit fallback for callers without a country; runtime entry points use current(). */
        fun fromLanguage(language: AppLanguage): AppMarket = fromCountry(language.countryCode)
    }
}
