package com.kineticafeel.push

import android.content.Context

internal class PushConfigRepository(
    private val context: Context,
) {
    private data class Snapshot(val contentJson: String, val policyJson: String, val bundle: PushConfigBundle)

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val bundledContent = context.assets.open(CONTENT_ASSET).bufferedReader().use { it.readText() }
    private val bundledPolicy = context.assets.open(POLICY_ASSET).bufferedReader().use { it.readText() }
    private val bundledGlobal = PushConfigParser.parseGlobal(
        context.assets.open(GLOBAL_ASSET).bufferedReader().use { it.readText() },
    )
    private val bundled = PushConfigParser.parseBundle(bundledContent, bundledPolicy, bundledGlobal)

    @Volatile
    private var current: Snapshot = loadInitial()

    fun snapshot(): PushConfigBundle = current.bundle

    suspend fun refreshRemote(provider: PushRemoteConfigProvider?) {
        if (provider == null) return
        val content = pushAttempt { provider.contentJson() }.getOrNull()?.takeIf { it.isNotBlank() }
        val policy = pushAttempt { provider.policyJson() }.getOrNull()?.takeIf { it.isNotBlank() }
        val globalRaw = pushAttempt { provider.globalJson() }.getOrNull()?.takeIf { it.isNotBlank() }
        val global = globalRaw?.let { pushAttempt { PushConfigParser.parseGlobal(it) }.getOrNull() }
        if (content == null && policy == null && global == null) return
        val previous = current
        val nextGlobal = global ?: previous.bundle.global
        // Content and type policy remain an atomic pair. Global settings are independently valid:
        // a broken copy/type update must not block the global kill switch or timer settings.
        val pair = if (content != null || policy != null) pushAttempt {
            parse(content ?: previous.contentJson, policy ?: previous.policyJson, nextGlobal)
        }.getOrNull() else null
        if (pair == null && global == null) return
        val next = pair ?: previous.copy(bundle = previous.bundle.copy(global = nextGlobal))
        prefs.edit().apply {
            if (pair != null) {
                putString(KEY_CONTENT, next.contentJson)
                putString(KEY_POLICY, next.policyJson)
            }
            if (global != null) putString(KEY_GLOBAL, globalRaw)
        }.apply()
        current = next
    }

    private fun parse(content: String, policy: String, global: PushGlobalPolicy): Snapshot {
        val parsed = PushConfigParser.parseBundle(content, policy, global)
        return Snapshot(content, policy, parsed.copy(content = parsed.content.withFallbackLocales(bundled.content)))
    }

    private fun loadInitial(): Snapshot {
        val cachedGlobal = prefs.readPushCachedString(KEY_GLOBAL)?.let {
            pushAttempt { PushConfigParser.parseGlobal(it) }
                .onFailure { prefs.edit().remove(KEY_GLOBAL).apply() }.getOrNull()
        } ?: bundledGlobal
        val cachedContent = prefs.readPushCachedString(KEY_CONTENT)
        val cachedPolicy = prefs.readPushCachedString(KEY_POLICY)
        if (!cachedContent.isNullOrBlank() && !cachedPolicy.isNullOrBlank()) {
            pushAttempt { parse(cachedContent, cachedPolicy, cachedGlobal) }
                .onSuccess { return it }
                .onFailure { prefs.edit().remove(KEY_CONTENT).remove(KEY_POLICY).apply() }
        }
        return Snapshot(bundledContent, bundledPolicy, bundled.copy(global = cachedGlobal))
    }

    private companion object {
        const val PREFS = "push_config_cache"
        const val KEY_CONTENT = "content_json"
        const val KEY_POLICY = "policy_json"
        const val KEY_GLOBAL = "global_json"
        const val CONTENT_ASSET = "push/push_content.json"
        const val POLICY_ASSET = "push/push_policy.json"
        const val GLOBAL_ASSET = "push/push_global.json"
    }
}

/** A wrong-typed preference is a bad cache too, not a fatal initialization error. */
internal fun android.content.SharedPreferences.readPushCachedString(key: String): String? =
    pushAttempt { getString(key, null) }.getOrElse { error ->
        PushDebugLogger("CashDramaPush").d("config_cache_error", "error" to "${error.javaClass.simpleName}: ${error.message}")
        pushAttempt { edit().remove(key).apply() }
        null
    }
