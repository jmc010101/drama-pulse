package com.kineticafeel.push

import org.json.JSONObject
import java.util.Locale

internal data class CashOutMarketingContent(val contentJson: String, val variantIds: List<String>)

internal object CashOutMarketingConfigParser {
    fun parseContentOrNull(raw: String?, onError: (Throwable) -> Unit = {}): CashOutMarketingContent? = runCatching {
        val root = JSONObject(requireNotNull(raw))
        require(listOf("enabled", "paidOnly", "dailyLimit", "triggers").none(root::has)) {
            "Delivery settings belong in the policy config"
        }
        val messages = root.getJSONArray("messages")
        require(messages.length() > 0)
        val ids = mutableListOf<String>()
        val variants = JSONObject()
        val placeholders = Regex("\\{([^{}]+)\\}")
        for (index in 0 until messages.length()) {
            val message = messages.getJSONObject(index)
            val id = message.getString("id")
            require(id.matches(Regex("[a-z][a-z0-9_]*")) && id !in ids)
            val configured = message.getJSONObject("locales")
            val locales = JSONObject()
            configured.keys().forEach { tag ->
                require(tag.matches(Regex("[A-Za-z]{2,3}([-_][A-Za-z0-9]{2,8})*")))
                val locale = Locale.forLanguageTag(tag.replace('_', '-')).toLanguageTag()
                require(!locales.has(locale)) { "Duplicate locale $locale" }
                val source = configured.getJSONObject(tag)
                val title = source.getString("title")
                val body = source.getString("body")
                require(title.isNotBlank() && body.isNotBlank())
                val copy = JSONObject()
                    .put("title", title)
                    .put("body", body)
                    .put("compactText", source.optString("compactText", body))
                    .put("cta", source.optString("cta", "View now"))
                    .put("compactCta", source.optString("compactCta", "View"))
                copy.keys().forEach { key ->
                    require(placeholders.findAll(copy.getString(key)).all { it.groupValues[1] in setOf("amount1", "amount2") })
                }
                locales.put(locale, copy)
            }
            require(locales.has("en")) { "Each message needs an English fallback" }
            ids += id
            variants.put(id, locales)
        }
        CashOutMarketingContent(
            variantIds = ids,
            contentJson = JSONObject().put("types", JSONObject().put(
                PushTypeIds.CASH_OUT_MARKETING,
                JSONObject().put("template", "reward_v1").put("icon", "withdraw").put("variants", variants),
            )).toString(),
        )
    }.onFailure(onError).getOrNull()
}
