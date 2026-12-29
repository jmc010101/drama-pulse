package com.kineticafeel.push

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Additional analytics contract. Existing push_* events remain independent. */
object NotificationTracking {
    const val ALLOW_START = "Notific_Allow_Start"
    const val ALLOW_RESULT = "Notific_Allow_Result"
    const val PULL = "Notific_Pull"
    const val SHOW = "Notific_Show"
    const val CLICK = "Notific_Click"
    const val ENTER = "Notific_Enter"
    const val SHOW_FAIL = "Notific_Show_Fail"
    private const val EXTRA_METADATA = "com.kineticafeel.push.extra.NOTIFIC_METADATA"
    @Volatile internal var reporter: PushReporter = PushReporter.NONE
    private val appState = NotificationAppState()
    private var observedApplication: Application? = null

    internal fun install(context: Context, reporter: PushReporter) {
        this.reporter = reporter
        runCatching {
            val application = context.applicationContext as? Application ?: return
            if (observedApplication === application) return
            application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) = appState.started()
                override fun onActivityResumed(activity: Activity) = appState.resumed()
                override fun onActivityStopped(activity: Activity) = appState.stopped()
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            })
            observedApplication = application
        }
    }

    private val pendingEntries = mutableListOf<NotificationTrackingValues>()
    private val residentDisplays = mutableMapOf<Int, NotificationTrackingValues>()

    /** Reuse the existing reporters and their SDK queues; isolate analytics failures only. */
    fun report(event: String, values: Map<String, Any>, eventReporter: PushReporter = reporter) {
        runCatching { eventReporter.report(event, values) }
    }

    internal fun shown(values: NotificationTrackingValues) = report(SHOW, values.properties())

    internal fun failed(type: Int, reason: String) {
        notificationFailureReason(reason)?.let {
            report(SHOW_FAIL, mapOf("reason" to it, "Notific_Type" to type))
        }
    }

    fun attach(intent: Intent, values: NotificationTrackingValues) {
        runCatching {
            intent.putExtra(EXTRA_METADATA, Bundle().apply {
                putInt("type", values.type)
                putInt("position", values.position)
                putString("priority", values.priority)
                putString("event_id", values.eventId)
                putString("title", values.title)
                putString("text", values.text)
            })
        }
    }

    internal fun read(intent: Intent): NotificationTrackingValues? = runCatching {
        val data = intent.getBundleExtra(EXTRA_METADATA) ?: return@runCatching null
        NotificationTrackingValues(data.getInt("type"), data.getInt("position"),
            data.getString("priority").orEmpty(), data.getString("event_id").orEmpty(),
            data.getString("title").orEmpty(), data.getString("text").orEmpty())
    }.getOrNull()

    /** Analytics metadata must never stop the Activity from consuming the original business extras. */
    fun opened(intent: Intent, fallback: NotificationTrackingValues) {
        runCatching {
            val values = read(intent) ?: fallback
            runCatching { intent.removeExtra(EXTRA_METADATA) }
            clicked(values, entersApp = true)
        }
    }

    internal fun clicked(values: NotificationTrackingValues, entersApp: Boolean) {
        report(CLICK, values.properties() + ("from_background" to !appState.foreground))
        if (entersApp) synchronized(pendingEntries) { pendingEntries += values }
    }

    /** Flush after Activity resume, so a tap alone never counts as successful entry. */
    fun appEntered() {
        val entries = synchronized(pendingEntries) { pendingEntries.toList().also { pendingEntries.clear() } }
        entries.forEach { report(ENTER, it.properties()) }
    }

    internal fun residentShown(id: Int, notification: Notification) {
        runCatching {
            val values = residentValues(notification)
            val changed = synchronized(residentDisplays) { residentDisplays.put(id, values) != values }
            // Playback progress ticks and service promotion/update must not inflate impressions.
            if (changed) shown(values)
        }
    }

    /** Read-only analytics check; do not recreate channels or change foreground-service state. */
    internal fun residentPromoted(context: Context, id: Int, notification: Notification) {
        runCatching {
            if (!PushPermission.isGranted(context)) return@runCatching
            val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
            if (manager.getNotificationChannel(notification.channelId)?.importance == NotificationManager.IMPORTANCE_NONE) {
                return@runCatching
            }
            residentShown(id, notification)
        }
    }

    internal fun permissionDenied(context: Context, type: Int) {
        runCatching {
            failed(type, if (PushPermission.hasRuntimePermission(context)) "notification_disabled" else "permission_denied")
        }
    }

    internal fun residentHidden(id: Int) { synchronized(residentDisplays) { residentDisplays.remove(id) } }

    internal fun residentValues(notification: Notification): NotificationTrackingValues = runCatching {
        NotificationTrackingValues.resident(
            notification.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
        )
    }.getOrElse { NotificationTrackingValues.resident("", "") }

}

data class NotificationTrackingValues(
    val type: Int,
    val position: Int = 1,
    val priority: String,
    val eventId: String,
    val title: String,
    val text: String,
) {
    fun properties(): Map<String, Any> = linkedMapOf(
        "Notific_Type" to type,
        "Notific_Position" to position,
        "Notific_Priority" to priority,
        "event_id" to eventId,
        "title" to title,
        "text" to text,
    )

    companion object {
        fun resident(title: String, text: String) = NotificationTrackingValues(
            type = 4, position = 2, priority = "low", eventId = "permanent", title = title, text = text,
        )
    }
}

/** Business ineligibility/duplicate dispatches are not notification display failures. */
internal fun notificationFailureReason(reason: String): String? = when (reason) {
    "permission_denied", "notification_disabled", "channel_disabled", "disabled",
    "quiet_hours", "foreground", "daily_limit", "daily_disabled", "frequency_5m" -> reason
    "foreground_changed", "foreground_changed_after_display", "foreground_changed_after_tracking" -> "foreground"
    else -> null
}

/** onStart precedes a stopped Activity's onNewIntent. Preserve background until resume. */
internal class NotificationAppState {
    private var startedActivities = 0
    @Volatile var foreground: Boolean = false
        private set

    fun started() { startedActivities++ }
    fun resumed() { foreground = true }
    fun stopped() {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0) foreground = false
    }
}
