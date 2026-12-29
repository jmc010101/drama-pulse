package com.kineticafeel.push

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Shared A/B foreground service. Only A follows playback activity and its inactivity deadline. */
class ResidentPlaybackService : Service() {
    private val timerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pushTimer = ResidentPushTimer(
        scope = timerScope,
        policies = PushCenter.residentTimerPolicy,
        onTick = { PushCenter.triggerAndAwait(PushTrigger(PushTriggerSource.SERVICE_TIMER)); Unit },
        log = { event, policy, error ->
            PushDebugLogger("CashDramaPush").d(event,
                "source" to PushTriggerSource.SERVICE_TIMER,
                "enabled" to policy?.enabled,
                "interval_minutes" to policy?.serviceTimerIntervalMinutes,
                "error" to error?.message)
        },
    )
    private val handler = Handler(Looper.getMainLooper())
    private val expire = Runnable {
        // A timeout queued before a mode change must never stop B.
        if (ResidentNotifications.state.needsPlaybackTimeout(ResidentNotifications.playing)) stopSession()
    }
    private var foregroundId: Int? = null
    private var inactivityTimeoutScheduled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ResidentNotifications.startRequested = false
        ResidentNotifications.service = this
        residentAttempt("service_start") {
            val content = ResidentNotifications.state.content
            if (content == null) {
                // A click / mode change may clear content before a dispatched start is delivered.
                // Create the fallback channel too, including cold starts with no in-memory session.
                try {
                    promote(ResidentNotifications.PLAYBACK_ID, ResidentNotifications.startupFallback(this))
                } finally {
                    finish()
                }
            } else {
                // Promote before executing controls to satisfy the startForegroundService deadline.
                if (promote(content.mode.notificationId, content.notification)) {
                    if (intent?.action == TOGGLE && content.mode == ResidentServiceMode.PLAYBACK) {
                        NotificationTracking.clicked(NotificationTracking.residentValues(content.notification), entersApp = false)
                        ResidentNotifications.togglePlayback?.invoke()
                    }
                    update()
                }
            }
        }.onFailure { fail(it) }
        return START_NOT_STICKY
    }

    private fun promote(id: Int, notification: Notification): Boolean = try {
        if (foregroundId != null && foregroundId != id) {
            foregroundId?.let(NotificationTracking::residentHidden)
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        ServiceCompat.startForeground(this, id, notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        if (foregroundId != id) {
            PushDebugLogger("ResidentNotification").d("ResidentNotification: shared service promoted mode=${ResidentNotifications.state.content?.mode} id=$id type=mediaPlayback")
        }
        foregroundId = id
        if (ResidentNotifications.state.content != null) {
            NotificationTracking.residentPromoted(this, id, notification)
        }
        true
    } catch (error: RuntimeException) {
        fail(error)
        false
    }

    internal fun update() {
        residentAttempt("service_update") { updateContent() }.onFailure { fail(it) }
    }

    private fun updateContent() {
        val content = ResidentNotifications.state.content
        if (content == null) { finish(); return }
        if (!ResidentNotifications.canPost(this, content.mode == ResidentServiceMode.PLAYBACK)) {
            ResidentNotifications.reportCannotPost(this)
            stopSession()
            return
        }
        if (foregroundId != content.mode.notificationId) {
            if (!promote(content.mode.notificationId, content.notification)) return
        } else {
            try {
                getSystemService(android.app.NotificationManager::class.java).notify(content.mode.notificationId, content.notification)
                NotificationTracking.residentShown(content.mode.notificationId, content.notification)
            } catch (error: RuntimeException) {
                fail(error)
                return
            }
        }
        pushTimer.start()
        if (!ResidentNotifications.state.needsPlaybackTimeout(ResidentNotifications.playing)) {
            handler.removeCallbacks(expire)
            inactivityTimeoutScheduled = false
        } else if (!inactivityTimeoutScheduled) {
            inactivityTimeoutScheduled = true
            handler.postDelayed(expire, 10 * 60 * 1000L)
            PushDebugLogger("ResidentNotification").d("ResidentNotification: A inactivity timeout scheduled (10 minutes)")
        }
    }

    private fun fail(error: Throwable) {
        val progress = ResidentNotifications.state.content?.takeIf { it.mode == ResidentServiceMode.PROGRESS }?.notification
        PushDebugLogger("ResidentNotification").d("ResidentNotification: shared foreground service failed: ${error.message}")
        stopSession()
        if (progress != null && ResidentNotifications.canPost(this, false)) {
            ResidentNotifications.postProgressFallback(this, progress)
        }
    }

    private fun stopSession() {
        runResidentCleanup(
            "clear_session" to { ResidentNotifications.clearSession() },
            "finish_service" to { finish() },
        )
    }

    internal fun finish() {
        runResidentCleanup(
            "stop_timer" to { pushTimer.stop() },
            "clear_service_reference" to {
                if (ResidentNotifications.service === this) ResidentNotifications.service = null
                inactivityTimeoutScheduled = false
                foregroundId?.let(NotificationTracking::residentHidden)
                foregroundId = null
            },
            "remove_timeout" to { handler.removeCallbacks(expire) },
            "stop_foreground" to { stopForeground(STOP_FOREGROUND_REMOVE) },
            "stop_service" to { stopSelf() },
        )
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (ResidentNotifications.state.keepAfterTaskRemoved()) {
            PushDebugLogger("ResidentNotification").d("ResidentNotification: B task removed; keeping shared foreground service and notification")
            update()
        } else {
            PushDebugLogger("ResidentNotification").d("ResidentNotification: A/empty task removed; stopping shared service")
            stopSession()
        }
    }
    override fun onDestroy() {
        try {
            runResidentCleanup(
                "stop_timer" to { pushTimer.stop() },
                "cancel_timer_scope" to { timerScope.cancel() },
                "clear_session" to {
                    if (ResidentNotifications.service === this) {
                        ResidentNotifications.service = null
                        ResidentNotifications.clearSession()
                    }
                },
                "remove_callbacks" to { handler.removeCallbacksAndMessages(null) },
            )
        } finally {
            super.onDestroy()
        }
    }

    companion object { internal const val TOGGLE = "com.kineticafeel.push.RESIDENT_TOGGLE" }
}
