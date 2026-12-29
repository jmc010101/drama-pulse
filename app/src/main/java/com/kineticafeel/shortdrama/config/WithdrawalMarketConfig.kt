package com.kineticafeel.shortdrama.config

import org.json.JSONObject
import java.util.Currency
import java.util.Locale

/** Parsed together and published atomically, so country, currency and channel always agree. */
internal data class WithdrawalMarketConfig(
    val defaultMarket: AppMarket,
    val countries: Map<String, AppMarket>,
) {
    companion object {
        const val FILE_NAME = "reward/withdrawal_market_config.json"
        private val localFields = setOf("email", "phone", "upi", "account_id", "bank_account", "bank_name")

        /** Minimal boot fallback, not a duplicate of the 47-country catalog. */
        fun fallback(): WithdrawalMarketConfig = WithdrawalMarketConfig(
            AppMarket("default", "USD", "en-US", 1.0, null),
            linkedMapOf(
                "us" to AppMarket("us", "USD", "en-US", 1.0, RealPayoutRoute.UNITED_STATES, paymentChannel = "tremendous"),
                "br" to AppMarket("br", "BRL", "pt-BR", 5.16, RealPayoutRoute.BRAZIL, paymentChannel = "pix"),
                "id" to AppMarket("id", "IDR", "id-ID", 16000.0, RealPayoutRoute.INDONESIA, currencyDecimals = 0, paymentChannel = "indonesia_wallet"),
            ),
        )

        fun parse(json: String?): WithdrawalMarketConfig {
            val fallback = fallback()
            val countries = fallback.countries.toMutableMap()
            val root = root(json)
            val default = root?.optJSONObject("default")?.let {
                runCatching { parseLocal(it, "default") }.getOrNull()
            }?.takeIf {
                it.currencyCode == "USD" && it.fallbackUsdRate == 1.0 &&
                    it.paymentChannel == "PayPal" && it.accountFields == listOf("email")
            } ?: fallback.defaultMarket

            for (obj in countryObjects(root, "localMarkets")) {
                runCatching {
                    val key = countryKey(obj)
                    require(key !in fallback.countries) { "Real payout country cannot be declared in local config" }
                    require(key !in countries) { "Duplicate country" }
                    countries[key] = parseLocal(obj, key)
                }
            }
            val seenReal = mutableSetOf<String>()
            for (obj in countryObjects(root, "realMarkets")) {
                runCatching {
                    val key = countryKey(obj)
                    val protocol = requireNotNull(fallback.countries[key]) { "Unsupported real payout country" }
                    require(seenReal.add(key)) { "Duplicate real payout country" }
                    require(obj.getString("payoutRoute") == protocol.payoutRoute!!.name) { "Country/route mismatch" }
                    require(obj.getString("paymentChannel") == protocol.paymentChannel) { "Country/channel mismatch" }
                    require(obj.getString("currencyCode") == protocol.currencyCode) { "Country/currency mismatch" }
                    countries[key] = parseCurrency(obj, key, protocol.payoutRoute).copy(
                        paymentChannel = protocol.paymentChannel, accountFields = emptyList(),
                    )
                }
            }
            return WithdrawalMarketConfig(default, countries.toMap())
        }

        private fun parseLocal(obj: JSONObject, key: String): AppMarket {
            require(!obj.has("payoutRoute")) { "Local config must not specify a real payout route" }
            val channel = obj.getString("paymentChannel").trim().also { require(it.isNotEmpty()) }
            val fields = obj.getJSONArray("accountFields").let { arr ->
                (0 until arr.length()).map { arr.getString(it) }
            }
            require(fields.all { it in localFields }) { "Unknown account field" }
            require((fields.size == 1 && fields.single() != "bank_name") || fields == listOf("bank_account", "bank_name")) {
                "Unsupported form structure"
            }
            return parseCurrency(obj, key, null).copy(paymentChannel = channel, accountFields = fields)
        }

        private fun parseCurrency(obj: JSONObject, key: String, route: RealPayoutRoute?): AppMarket {
            val code = obj.getString("currencyCode")
            Currency.getInstance(code)
            val locale = obj.getString("currencyLocale")
            require(Locale.forLanguageTag(locale).language.isNotBlank())
            val rate = obj.getDouble("fallbackUsdRate")
            require(rate.isFinite() && rate > 0 && (code != "USD" || rate == 1.0))
            val decimals = obj.getInt("currencyDecimals")
            require(decimals in 0..3)
            val symbol = if (obj.has("currencySymbol")) obj.getString("currencySymbol").also { require(it.isNotBlank()) } else null
            return AppMarket(key, code, locale, rate, route, symbol, decimals)
        }

        private fun countryKey(obj: JSONObject): String = obj.getString("country").trim().lowercase(Locale.ROOT).also {
            require(it.matches(Regex("[a-z]{2}"))) { "Expected ISO country code" }
        }
        private fun root(json: String?): JSONObject? = json?.let { runCatching { JSONObject(it) }.getOrNull() }
        private fun countryObjects(root: JSONObject?, key: String): List<JSONObject> = root?.optJSONArray(key)?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }.orEmpty()
    }
}
