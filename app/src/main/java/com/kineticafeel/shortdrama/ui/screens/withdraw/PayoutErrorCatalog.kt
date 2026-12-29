package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.content.Context
import com.kineticafeel.shortdrama.i18n.AppLanguage
import net.corekit.core.log.CoreLogger
import org.json.JSONObject

/**
 * 支付服务错误码目录。错误码、用户消息及全部翻译统一来自 assets JSON，服务端 Message 不参与 UI 展示。
 */
class PayoutErrorCatalog private constructor(
    private val defaultMessageKey: String,
    private val resultMessageKeys: Map<Int, String>,
    private val httpMessageKeys: Map<Int, String>,
    private val messages: Map<String, Map<String, String>>,
) {
    fun message(
        language: AppLanguage,
        resultCode: Int? = null,
        httpCode: Int? = null,
    ): String {
        val messageKey = httpCode?.let(httpMessageKeys::get)
            ?: resultCode?.let(resultMessageKeys::get)
            ?: defaultMessageKey
        val translations = messages[messageKey] ?: messages.getValue(defaultMessageKey)
        return translations[language.tag]
            ?: translations[AppLanguage.ENGLISH.tag]
            ?: FALLBACK_ENGLISH_MESSAGE
    }

    internal fun hasResultCode(code: Int): Boolean = resultMessageKeys.containsKey(code)

    internal fun supportedResultCodes(): Set<Int> = resultMessageKeys.keys

    companion object {
        private const val LOG = "PayoutErrorCatalog"
        private const val ASSET_PATH = "payout/payout_error_messages.json"
        private const val FALLBACK_ENGLISH_MESSAGE = "Withdrawal failed. Please try again."

        fun load(context: Context): PayoutErrorCatalog = runCatching {
            context.assets.open(ASSET_PATH).bufferedReader().use { parse(it.readText()) }
        }.onFailure { error ->
            CoreLogger.w("$LOG: failed to load $ASSET_PATH, error=${error.message}")
        }.getOrElse { fallback() }

        internal fun parse(jsonText: String): PayoutErrorCatalog {
            val root = JSONObject(jsonText)
            require(root.getInt("schemaVersion") == 1) { "Unsupported payout error schema" }
            val defaultMessageKey = root.getString("defaultMessage").trim()
            require(defaultMessageKey.isNotEmpty()) { "Payout default message key must not be blank" }

            val messages = root.getJSONObject("messages").toStringMap { key, value ->
                val translations = value as? JSONObject
                    ?: error("Payout message $key must be an object")
                AppLanguage.entries.associate { language ->
                    val text = translations.optString(language.contentTag).trim()
                    require(text.isNotEmpty()) {
                        "Payout message $key missing translation ${language.tag}"
                    }
                    language.tag to text
                }
            }
            require(messages.containsKey(defaultMessageKey)) {
                "Payout default message $defaultMessageKey is missing"
            }

            val resultMessageKeys = root.getJSONObject("resultCodes").toIntMap { code, value ->
                val definition = value as? JSONObject
                    ?: error("Payout result $code must be an object")
                require(definition.optString("name").isNotBlank()) {
                    "Payout result $code missing name"
                }
                require(definition.optString("description").isNotBlank()) {
                    "Payout result $code missing description"
                }
                definition.getString("message").also { messageKey ->
                    require(messages.containsKey(messageKey)) {
                        "Payout result $code references unknown message $messageKey"
                    }
                }
            }
            val httpMessageKeys = root.getJSONObject("httpCodes").toIntMap { code, value ->
                val messageKey = value as? String
                    ?: error("Payout HTTP $code message key must be a string")
                require(messages.containsKey(messageKey)) {
                    "Payout HTTP $code references unknown message $messageKey"
                }
                messageKey
            }
            return PayoutErrorCatalog(
                defaultMessageKey = defaultMessageKey,
                resultMessageKeys = resultMessageKeys,
                httpMessageKeys = httpMessageKeys,
                messages = messages,
            )
        }

        internal fun fallback(): PayoutErrorCatalog = PayoutErrorCatalog(
            defaultMessageKey = "generic",
            resultMessageKeys = emptyMap(),
            httpMessageKeys = emptyMap(),
            messages = mapOf(
                "generic" to mapOf(AppLanguage.ENGLISH.tag to FALLBACK_ENGLISH_MESSAGE)
            ),
        )

        private inline fun <T> JSONObject.toStringMap(
            transform: (String, Any) -> T,
        ): Map<String, T> = buildMap {
            val iterator = keys()
            while (iterator.hasNext()) {
                val key = iterator.next()
                put(key, transform(key, this@toStringMap.get(key)))
            }
        }

        private inline fun <T> JSONObject.toIntMap(
            transform: (Int, Any) -> T,
        ): Map<Int, T> = buildMap {
            val iterator = keys()
            while (iterator.hasNext()) {
                val key = iterator.next()
                val code = key.toIntOrNull() ?: error("Invalid payout error code $key")
                put(code, transform(code, this@toIntMap.get(key)))
            }
        }
    }
}
