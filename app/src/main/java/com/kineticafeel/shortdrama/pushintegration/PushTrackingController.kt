package com.kineticafeel.shortdrama.pushintegration

import android.app.Activity
import android.content.ContextWrapper
import androidx.core.app.ActivityCompat
import com.kineticafeel.push.NotificationTracking
import android.content.Context
import com.kineticafeel.push.PushPermission
import com.kineticafeel.push.PushReporter
import com.kineticafeel.push.PushReportEvents
import com.kineticafeel.push.PushTriggerSource
import com.kineticafeel.push.PushTypeIds
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics

/** Owns the public analytics contract for notification permission and push lifecycle events. */
object PushTrackingController : PushReporter {
    private val permissionRequests = NotificationPermissionRequestTracking()

    object PermissionSource {
        const val LAUNCH = "launch"
        const val TASK_TAB = "task_tab"
        const val SETTINGS_RETURN = "settings_return"
    }

    override fun report(eventName: String, values: Map<String, Any>) {
        val normalized = normalizePushTrackingValues(eventName, values)
        if (normalized.isNotEmpty() || eventName == PushReportEvents.FCM_TOKEN_REPORT_FAILURE) {
            ReelPerksAnalytics.pushTracking(eventName, normalized)
        }
    }

    fun permissionDialogShown(context: Context, source: String) {
        PushPermission.markRequestAttempted(context)
        ReelPerksAnalytics.pushTracking(
            EVENT_PERMISSION_DIALOG_SHOW,
            mapOf("source" to source),
        )
        permissionRequests.started(source, context.notificationPermissionRationale())
        NotificationTracking.report(NotificationTracking.ALLOW_START, permissionPositionValues(source), this)
    }

    /** Records the SDK state first, while reporting the denial count from before this result. */
    fun permissionResult(context: Context, source: String, granted: Boolean) {
        val denyCountBefore = PushPermission.denialCount(context)
        PushPermission.recordRequestResult(context, granted)
        ReelPerksAnalytics.pushTracking(
            EVENT_PERMISSION_RESULT,
            mapOf(
                "source" to source,
                "result" to if (granted) RESULT_ALLOW else RESULT_DENY,
                "deny_count" to denyCountBefore,
            ),
        )
        runCatching {
            reportPermissionResult(source, permissionRequests.result(
                source, granted, context.notificationPermissionRationale(),
            ))
        }
    }

    fun permissionSettingsOpened(context: Context, source: String) {
        ReelPerksAnalytics.pushTracking(
            EVENT_PERMISSION_RESULT,
            mapOf(
                "source" to source,
                "result" to RESULT_OPEN_SETTINGS,
                "deny_count" to PushPermission.denialCount(context),
            ),
        )
        runCatching {
            reportPermissionResult(source, permissionRequests.result(
                source, PushPermission.isGranted(context), shouldShowRationale = null,
            ))
        }
    }

    fun permissionStatus(context: Context, source: String) {
        ReelPerksAnalytics.pushTracking(
            EVENT_PERMISSION_STATUS,
            mapOf(
                "source" to source,
                "status" to PushPermission.status(context).wire,
                "channel_status" to PushPermission.channelStatus(context).wire,
            ),
        )
    }

    fun permissionDefaultAllowed(context: Context, source: String) {
        runCatching {
            if (PushPermission.isGranted(context)) reportPermissionResult(source, "allow1")
        }
    }

    private fun reportPermissionResult(source: String, result: String) {
        NotificationTracking.report(NotificationTracking.ALLOW_RESULT,
            permissionPositionValues(source) + ("Result" to result), this)
    }

    private const val EVENT_PERMISSION_DIALOG_SHOW = "push_permission_dialog_show"
    private const val EVENT_PERMISSION_RESULT = "push_permission_result"
    private const val EVENT_PERMISSION_STATUS = "push_permission_status"
    private const val RESULT_ALLOW = "allow"
    private const val RESULT_DENY = "deny"
    private const val RESULT_OPEN_SETTINGS = "open_settings"
}

internal fun normalizePushTrackingValues(
    eventName: String,
    values: Map<String, Any>,
): Map<String, Any> {
    val allowedKeys = when (eventName) {
        PushReportEvents.FCM_TOKEN_REPORT_SUCCESS -> listOf("token")
        PushReportEvents.FCM_TOKEN_REPORT_FAILURE -> emptyList()
        NotificationTracking.ALLOW_START -> listOf("Notific_Allow_Position")
        NotificationTracking.ALLOW_RESULT -> listOf("Notific_Allow_Position", "Result")
        NotificationTracking.PULL -> listOf("topic")
        NotificationTracking.SHOW, NotificationTracking.ENTER -> listOf(
            "Notific_Type", "Notific_Position", "Notific_Priority", "event_id", "title", "text",
        )
        NotificationTracking.CLICK -> listOf(
            "Notific_Type", "Notific_Position", "Notific_Priority", "event_id", "title", "text", "from_background",
        )
        NotificationTracking.SHOW_FAIL -> listOf("reason", "Notific_Type")
        PushReportEvents.INTERCEPT -> listOf(
            "push_language",
            "push_id",
            "push_type",
            "trigger",
            "copy_variant",
            "recall_stage",
            "intercept_reason",
        )
        PushReportEvents.SEND -> listOf(
            "push_language",
            "push_id",
            "push_type",
            "trigger",
            "copy_variant",
            "recall_stage",
            "target_page",
        )
        PushReportEvents.CLICK -> listOf(
            "push_language",
            "push_id",
            "push_type",
            "copy_variant",
            "recall_stage",
            "target_page",
            "app_state",
        )
        PushReportEvents.FCM_RECEIVE -> listOf("message_id", "recall_stage", "app_state")
        else -> return emptyMap()
    }

    val normalized = linkedMapOf<String, Any>()
    allowedKeys.forEach { key ->
        val value = values[key] ?: return@forEach
        normalized[key] = when (key) {
            "push_type" -> normalizePushType(value)
            "trigger" -> normalizeTrigger(value)
            "copy_variant" -> if (values["push_type"] == PushTypeIds.CASH_OUT_MARKETING) {
                value.toString()
            } else normalizeCopyVariant(value)
            "recall_stage" -> normalizeRecallStage(value)
            "intercept_reason" -> normalizeInterceptReason(value)
            else -> value
        }
    }
    return normalized
}

private fun normalizePushType(value: Any): String = when (value.toString().lowercase()) {
    PushTypeIds.CHECK_IN -> "checkin_remind"
    PushTypeIds.WITHDRAW_SPRINT -> "withdraw_remind"
    PushTypeIds.NEW_EPISODES -> "new_episode"
    PushTypeIds.RETENTION -> "churn_recall"
    PushTypeIds.TREASURE_CHEST -> "chest_remind"
    else -> value.toString().lowercase()
}

private fun normalizeTrigger(value: Any): String = when (value.toString().uppercase()) {
    PushTriggerSource.DEVICE_UNLOCK.name -> "device_unlock"
    PushTriggerSource.APP_BACKGROUND.name -> "app_background"
    PushTriggerSource.PERIODIC_WORK.name -> "work_manager_timer"
    PushTriggerSource.SERVICE_TIMER.name -> "foreground_service_timer"
    PushTriggerSource.FCM.name -> "fcm_receive"
    else -> value.toString().lowercase()
}

private fun normalizeCopyVariant(value: Any): String = when (value.toString().lowercase()) {
    "br_high_balance", "brazil_special" -> "brazil_special"
    else -> "default"
}

private fun normalizeRecallStage(value: Any): String = when (value.toString().lowercase()) {
    "inactive_24h", "24h" -> "24h"
    "inactive_48h", "48h" -> "48h"
    else -> value.toString().lowercase()
}

private fun normalizeInterceptReason(value: Any): String = when (value.toString().lowercase()) {
    "permission" -> "permission_denied"
    "cooldown" -> "frequency_5m"
    else -> value.toString().lowercase()
}

private fun Context.permissionActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext !== this) baseContext.permissionActivity() else null
    else -> null
}

private fun Context.notificationPermissionRationale(): Boolean? = runCatching {
    permissionActivity()?.let {
        ActivityCompat.shouldShowRequestPermissionRationale(it, PushPermission.runtimePermission)
    }
}.getOrNull()

/** Main-thread analytics state only; never changes the SDK's request/denial counters. */
internal class NotificationPermissionRequestTracking {
    private val rationaleBeforeRequest = mutableMapOf<String, Boolean?>()

    fun started(source: String, shouldShowRationale: Boolean?) {
        rationaleBeforeRequest[source] = shouldShowRationale
    }

    fun result(source: String, granted: Boolean, shouldShowRationale: Boolean?): String {
        val before = rationaleBeforeRequest.remove(source)
        // false -> false also occurs when the first dialog is dismissed. Only a
        // true -> false transition confirms permanent denial during this request.
        return notificationPermissionResult(granted,
            permanentlyDenied = before == true && shouldShowRationale == false)
    }
}

internal fun permissionPositionValues(source: String): Map<String, Any> = mapOf(
    "Notific_Allow_Position" to when (source) {
        PushTrackingController.PermissionSource.LAUNCH -> "Appstart"
        PushTrackingController.PermissionSource.TASK_TAB, PushTrackingController.PermissionSource.SETTINGS_RETURN -> "TaskTab"
        else -> source
    },
)

internal fun notificationPermissionResult(granted: Boolean, permanentlyDenied: Boolean): String = when {
    granted -> "allow"
    permanentlyDenied -> "denied_forever"
    else -> "denied"
}
