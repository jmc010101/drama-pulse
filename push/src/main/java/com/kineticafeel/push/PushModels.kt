package com.kineticafeel.push

import android.content.Context

/** All platform trigger sources converge on [PushCenter.trigger]. */
enum class PushTriggerSource {
    APP_BACKGROUND,
    DEVICE_UNLOCK,
    PERIODIC_WORK,
    SERVICE_TIMER,
    FCM,
}

enum class PushDestination(val wire: String) {
    HOME("home"),
    TASKS("tasks");

    companion object {
        fun fromWire(value: String?): PushDestination? = entries.firstOrNull { it.wire == value }
    }
}

data class PushTrigger(
    val source: PushTriggerSource,
    val externalEventId: String? = null,
) {
    /** Production FCM messages are data-only. */
    internal val notificationType: Int get() = if (source == PushTriggerSource.FCM) 3 else 1
}

data class PushCandidate(
    val variant: String = "default",
    val arguments: Map<String, String> = emptyMap(),
    /** Optional analytics dimensions that must survive notification display and open. */
    val trackingValues: Map<String, String> = emptyMap(),
    /** Daily quota key. Defaults to the type id when omitted. */
    val quotaKey: String? = null,
    /** A persistent once-only key, used by the 24h/48h retention stages. */
    val onceKey: String? = null,
    /** BCP-47 App locale used to resolve content. Missing copies fall back to English. */
    val localeTag: String = "en",
)

/** App-owned business evaluation result. Ineligible results carry a stable diagnostic reason code. */
sealed interface PushCandidateResult {
    data class Eligible(val candidate: PushCandidate) : PushCandidateResult

    data class Ineligible(val reason: String) : PushCandidateResult {
        init {
            require(reason.isNotBlank()) { "Push ineligible reason must not be blank" }
        }
    }
}

data class PushEvaluationRequest(
    val source: PushTriggerSource,
    val nowMillis: Long,
    val rules: PushRuleValues,
    /** Ordered IDs from the same content snapshot used for this dispatch. */
    val variantIds: List<String> = emptyList(),
)

fun interface PushCandidateProvider {
    suspend fun evaluate(typeId: String, request: PushEvaluationRequest): PushCandidateResult

}

interface PushLifecycleListener {
    fun onAppForegrounded(nowMillis: Long) = Unit
    fun onAppBackgrounded(nowMillis: Long) = Unit
}

fun interface PushAssetResolver {
    /** Returns an app drawable/mipmap resource for a configured icon key, or 0 to use the fallback. */
    fun resolveDrawable(iconKey: String): Int
}

/** App-owned audience gate for FCM app-icon number badges. */
fun interface PushBadgeEligibilityProvider {
    fun isEligible(): Boolean

    companion object {
        val NONE = PushBadgeEligibilityProvider { false }
    }
}

interface PushRemoteConfigProvider {
    suspend fun contentJson(): String?
    suspend fun policyJson(): String?
    suspend fun globalJson(): String? = null
    suspend fun cashOutMarketingContentJson(): String? = null
}

fun interface PushReporter {
    fun report(eventName: String, values: Map<String, Any>)

    companion object {
        val NONE = PushReporter { _, _ -> }
    }
}

object PushReportEvents {
    const val FCM_TOKEN_REPORT_SUCCESS = "fcm_token_report_suc"
    const val FCM_TOKEN_REPORT_FAILURE = "fcm_token_report_fail"
    const val INTERCEPT = "push_intercept"
    const val SEND = "push_send"
    const val CLICK = "push_click"
    const val FCM_RECEIVE = "fcm_receive"
}

data class FcmUploadOptions(
    val baseUrl: String,
    val path: String,
    val secret: String,
    val packageOverride: String = "",
    val tokenParam: String = "rew",
    val userIdParam: String = "wat",
    val packageParam: String = "tkn",
    val signatureParam: String = "sug",
)

data class PushInstallOptions(
    val launchActivityClassName: String,
    val fcmUpload: FcmUploadOptions? = null,
    val logTag: String = "CashDramaPush",
)

data class PushOpen(
    val pushId: String,
    val typeId: String,
    val destination: PushDestination,
)

data class PushDispatchResult(
    val displayedTypes: List<String> = emptyList(),
    val skippedReason: String? = null,
)

object PushTypeIds {
    const val CHECK_IN = "check_in"
    const val WITHDRAW_SPRINT = "withdraw_sprint"
    const val TREASURE_CHEST = "treasure_chest"
    const val NEW_EPISODES = "new_episodes"
    const val RETENTION = "retention"
    const val CASH_OUT_MARKETING = "cash_out_marketing"

    val supported = setOf(CHECK_IN, WITHDRAW_SPRINT, TREASURE_CHEST, NEW_EPISODES, RETENTION, CASH_OUT_MARKETING)
}

class PushRuleValues internal constructor(
    private val values: Map<String, Any?> = emptyMap(),
) {
    @Suppress("UNCHECKED_CAST")
    fun child(key: String): PushRuleValues =
        PushRuleValues(values[key] as? Map<String, Any?> ?: emptyMap())

    fun int(key: String, default: Int = 0): Int = when (val value = values[key]) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: default
        else -> default
    }

    fun long(key: String, default: Long = 0L): Long = when (val value = values[key]) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: default
        else -> default
    }

    fun double(key: String, default: Double = 0.0): Double = when (val value = values[key]) {
        is Number -> value.toDouble()
        is String -> value.toDoubleOrNull() ?: default
        else -> default
    }

    fun boolean(key: String, default: Boolean = false): Boolean = when (val value = values[key]) {
        is Boolean -> value
        is String -> value.toBooleanStrictOrNull() ?: default
        else -> default
    }
}

internal fun Context.appContext(): Context = applicationContext ?: this
