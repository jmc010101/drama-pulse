package com.kineticafeel.push

import android.content.Context

object CashOutMarketingConfigKeys {
    const val CONTENT_REMOTE_KEY = "cash_out_marketing_content_config"
}

/** Owns marketing copy only. Delivery settings live in push_policy.json / push_policy_config. */
internal class CashOutMarketingConfigRepository(
    private val context: Context,
    private val logger: PushDebugLogger,
) {
    private val prefs = context.getSharedPreferences("cash_out_marketing_config", Context.MODE_PRIVATE)
    @Volatile private var current: CashOutMarketingContent? = loadInitial()

    fun snapshot(): CashOutMarketingContent? = current

    private fun loadInitial(): CashOutMarketingContent? {
        val cached = parseContent(prefs.readPushCachedString(KEY_CONTENT), "cache")
        if (cached == null) prefs.edit().remove(KEY_CONTENT).apply()
        val bundled = if (cached == null) pushAttempt {
            context.assets.open(CONTENT_ASSET).bufferedReader().use { it.readText() }
        }.onFailure { configError("asset", it) }.getOrNull() else null
        return (cached ?: parseContent(bundled, "asset")).also { content ->
            logger.d("marketing_config_loaded", "success" to (content != null),
                "content_source" to if (cached != null) "cache" else "asset",
                "variant_count" to content?.variantIds?.size)
        }
    }

    suspend fun refreshRemote(provider: PushRemoteConfigProvider?) {
        if (provider == null) return
        val raw = pushAttempt { provider.cashOutMarketingContentJson() }
            .onFailure { configError("remote", it) }.getOrNull()
        val content = parseContent(raw, "remote") ?: return
        prefs.edit().putString(KEY_CONTENT, raw).apply()
        current = content
        logger.d("marketing_config_updated", "content_updated" to true,
            "variant_count" to content.variantIds.size)
    }

    private fun parseContent(raw: String?, source: String): CashOutMarketingContent? =
        raw?.takeIf { it.isNotBlank() }?.let {
            CashOutMarketingConfigParser.parseContentOrNull(it) { error -> configError(source, error) }
        }

    private fun configError(source: String, error: Throwable) {
        logger.d("marketing_config_error", "config_part" to "content", "config_source" to source,
            "error" to "${error.javaClass.simpleName}: ${error.message}")
    }

    private companion object {
        const val KEY_CONTENT = "content_json"
        const val CONTENT_ASSET = "push/cash_out_marketing_content.json"
    }
}
