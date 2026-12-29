package com.kineticafeel.push

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

internal class FcmClient(
    private val context: Context,
    private val options: FcmUploadOptions?,
    private val logger: PushDebugLogger,
    private val reporter: PushReporter,
) {
    private val uploader = options?.let { FcmTokenUploader(context, it, logger, reporter) }

    fun initialize() {
        logger.d(
            "fcm_token_load_start",
            "upload_configured" to (uploader != null),
        )
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->
                logger.d(
                    "fcm_token_loaded",
                    "token_source" to TOKEN_SOURCE_INITIAL,
                    "token_fingerprint" to tokenFingerprint(token),
                    "token_length" to token.trim().length,
                )
                logger.d("fcm_token_copy", "token" to token.trim())
                uploadOrLogSkip(token, TOKEN_SOURCE_INITIAL)
            }
            .addOnFailureListener { error ->
                logger.d("fcm_token_load_failed", "error" to error.message.orEmpty())
                reportFcmTokenResult(reporter, success = false)
            }
    }

    fun onNewToken(token: String) {
        logger.d(
            "fcm_token_refreshed",
            "token_source" to TOKEN_SOURCE_REFRESH,
            "token_fingerprint" to tokenFingerprint(token),
            "token_length" to token.trim().length,
        )
        logger.d("fcm_token_copy", "token" to token.trim())
        uploadOrLogSkip(token, TOKEN_SOURCE_REFRESH)
    }

    private fun uploadOrLogSkip(token: String, source: String) {
        val tokenUploader = uploader
        if (tokenUploader == null) {
            logger.d(
                "fcm_token_upload_skip",
                "token_source" to source,
                "token_fingerprint" to tokenFingerprint(token),
                "reason" to "fcm_upload_not_configured",
            )
            reportFcmTokenResult(reporter, success = false)
            return
        }
        tokenUploader.upload(token, source)
    }

}

private class FcmTokenUploader(
    private val context: Context,
    private val options: FcmUploadOptions,
    private val logger: PushDebugLogger,
    private val reporter: PushReporter,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val uploadGate = FcmUploadGate()
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun upload(token: String, source: String) {
        val cleanToken = token.trim()
        val fingerprint = tokenFingerprint(cleanToken)
        if (cleanToken.isBlank()) {
            logger.d(
                "fcm_token_upload_skip",
                "token_source" to source,
                "token_fingerprint" to fingerprint,
                "reason" to "blank_token",
            )
            reportFcmTokenResult(reporter, success = false)
            return
        }
        val userId = userId()
        // Only merge concurrent requests. A previous success must never suppress a new startup.
        val uploadKey = "${userId}_$cleanToken"
        if (!uploadGate.begin(uploadKey)) {
            logger.d(
                "fcm_token_upload_skip",
                "token_source" to source,
                "token_fingerprint" to fingerprint,
                "reason" to "upload_in_progress",
            )
            return
        }
        logger.d(
            "fcm_token_upload_start",
            "token_source" to source,
            "token_fingerprint" to fingerprint,
            "token_length" to cleanToken.length,
            "package" to options.packageOverride.trim().ifBlank { context.packageName },
        )
        scope.launch {
            try {
                val success = uploadNow(cleanToken, userId, source)
                reportFcmTokenResult(reporter, success, cleanToken)
            } catch (error: Exception) {
                reportFcmTokenResult(reporter, success = false)
                logger.d(
                    "fcm_token_upload_result",
                    "token_source" to source,
                    "token_fingerprint" to fingerprint,
                    "success" to false,
                    "error" to error.javaClass.simpleName,
                )
            } finally {
                uploadGate.finish(uploadKey)
            }
        }
    }

    private suspend fun uploadNow(
        token: String,
        userId: String,
        source: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val pkg = options.packageOverride.trim().ifBlank { context.packageName }
            val signature = signature(token, userId, pkg)
            val base = options.baseUrl.trim().trimEnd('/')
            val path = options.path.trim().trimStart('/')
            val url = "$base/$path".toHttpUrl().newBuilder()
                .addQueryParameter(options.tokenParam, token)
                .addQueryParameter(options.userIdParam, userId)
                .addQueryParameter(options.packageParam, pkg)
                .build()
            val request = Request.Builder().url(url).get().header(options.signatureParam, signature).build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val success = isFcmUploadSuccessful(response.isSuccessful, body)
                if (success) {
                    logger.d(
                        "fcm_token_upload_result",
                        "token_source" to source,
                        "token_fingerprint" to tokenFingerprint(token),
                        "success" to true,
                        "http_code" to response.code,
                    )
                } else {
                    logger.d(
                        "fcm_token_upload_result",
                        "token_source" to source,
                        "token_fingerprint" to tokenFingerprint(token),
                        "success" to false,
                        "http_code" to response.code,
                        "error" to "http=${response.code}",
                    )
                }
                success
            }
        }

    @Synchronized
    private fun userId(): String {
        prefs.getString(KEY_USER_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        return "${UUID.randomUUID()}-${System.currentTimeMillis()}".also {
            prefs.edit().putString(KEY_USER_ID, it).apply()
        }
    }

    private fun signature(token: String, userId: String, pkg: String): String {
        return options.uploadSignature(token, userId, pkg)
    }

    private companion object {
        const val PREFS = "fcm_token_upload_status"
        const val KEY_USER_ID = "fcm_upload_user_id"
    }
}

private const val TOKEN_SOURCE_INITIAL = "initial"
private const val TOKEN_SOURCE_REFRESH = "refresh"

internal fun FcmUploadOptions.uploadSignature(token: String, userId: String, pkg: String): String {
    val params = mapOf(packageParam to pkg, tokenParam to token, userIdParam to userId)
    val value = params.toSortedMap().entries.joinToString("&") { (key, item) -> "$key=$item" }
    val digest = MessageDigest.getInstance("MD5").digest((secret + value).toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/** Deliberately process-local: no persisted success state or token-based lifetime deduplication. */
internal class FcmUploadGate {
    private val inFlight = mutableSetOf<String>()

    @Synchronized fun begin(key: String): Boolean = inFlight.add(key)
    @Synchronized fun finish(key: String) { inFlight.remove(key) }
}

internal fun reportFcmTokenResult(reporter: PushReporter, success: Boolean, token: String = "") {
    // Tracking SDK failures must not change upload outcome, trigger duplicate events or retain the gate.
    runCatching {
        if (success) reporter.report(PushReportEvents.FCM_TOKEN_REPORT_SUCCESS, mapOf("token" to token))
        else reporter.report(PushReportEvents.FCM_TOKEN_REPORT_FAILURE, emptyMap())
    }
}

internal fun isFcmUploadSuccessful(httpSuccessful: Boolean, body: String): Boolean {
    if (!httpSuccessful) return false
    val code = runCatching { JSONObject(body).opt("code") }.getOrNull()
    return code == 0 || code == "0"
}

private fun tokenFingerprint(token: String): String {
    val cleanToken = token.trim()
    if (cleanToken.isEmpty()) return "无"
    val digest = MessageDigest.getInstance("SHA-256").digest(cleanToken.toByteArray())
    return digest.take(6).joinToString("") { "%02x".format(it) }
}
