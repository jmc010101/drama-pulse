package com.kineticafeel.shortdrama.config

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一组开屏轮换文案。key 使用 BCP-47 语言 tag（如 en / zh-CN / pt-BR）。
 */
data class SplashTagline(
    val texts: Map<String, String>,
) {
    fun localized(tag: String): String =
        texts.localizedText(tag).orEmpty()
}

/**
 * 开屏金钱标语配置。数组顺序就是展示顺序。
 */
data class SplashTaglineConfig(
    val taglines: List<SplashTagline>,
) {
    companion object {
        val DEFAULT = SplashTaglineConfig(
            taglines = listOf(
                tagline(
                    en = "Watch. Earn. Cash Out.",
                    zhCn = "看剧。赚钱。提现。",
                    zhTw = "看劇。賺錢。提現。",
                    ja = "視聴。稼ぐ。出金。",
                    ko = "시청. 적립. 출금.",
                    ptBr = "Assista. Ganhe. Saque.",
                ),
                tagline(
                    en = "We share ad revenue with you",
                    zhCn = "广告收益与你分成",
                    zhTw = "廣告收益與你分成",
                    ja = "広告収益をあなたとシェア",
                    ko = "광고 수익을 함께 나눠요",
                    ptBr = "Dividimos a receita de anúncios com você",
                ),
                tagline(
                    en = "Cash out via {payment_method}",
                    zhCn = "通过 {payment_method} 提现",
                    zhTw = "透過 {payment_method} 提現",
                    ja = "{payment_method}で出金",
                    ko = "{payment_method}로 출금",
                    ptBr = "Saques via {payment_method}",
                ),
            ),
        )

        private fun tagline(
            en: String,
            zhCn: String,
            zhTw: String,
            ja: String,
            ko: String,
            ptBr: String,
        ): SplashTagline = SplashTagline(
            mapOf(
                "en" to en,
                "zh-CN" to zhCn,
                "zh-TW" to zhTw,
                "ja" to ja,
                "ko" to ko,
                "pt-BR" to ptBr,
            )
        )
    }
}

/**
 * 从 assets/app/splash_taglines_config.json 读取开屏金钱标语配置。
 *
 * JSON 根结构：
 * [
 *   { "en": "...", "zh-CN": "...", "pt-BR": "..." },
 *   ...
 * ]
 */
object SplashTaglineConfigLoader {

    private const val FILE_NAME = "app/splash_taglines_config.json"

    fun load(context: Context): SplashTaglineConfig = runCatching {
        val raw = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
        parse(JSONArray(raw))
    }.getOrDefault(SplashTaglineConfig.DEFAULT)

    internal fun parse(array: JSONArray): SplashTaglineConfig {
        val taglines = buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                parseTagline(obj)?.let(::add)
            }
        }.ifEmpty { SplashTaglineConfig.DEFAULT.taglines }
        return SplashTaglineConfig(taglines = taglines)
    }

    private fun parseTagline(obj: JSONObject): SplashTagline? {
        val texts = buildMap {
            obj.keys().forEach { key ->
                if (key.startsWith("_")) return@forEach
                val value = obj.optString(key).trim()
                if (value.isNotEmpty()) put(key, value)
            }
        }
        return texts.takeIf { it.isNotEmpty() }?.let(::SplashTagline)
    }
}

private fun Map<String, String>.localizedText(tag: String): String? =
    this[tag].takeNonBlank()
        ?: this[tag.substringBefore("-")].takeNonBlank()
        ?: this["en"].takeNonBlank()
        ?: values.firstOrNull { it.isNotBlank() }

private fun String?.takeNonBlank(): String? = this?.takeIf { it.isNotBlank() }
