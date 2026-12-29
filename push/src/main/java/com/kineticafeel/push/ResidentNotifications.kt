package com.kineticafeel.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import java.util.Locale
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** 只负责通知和 Service；剧集、广告、渠道、经济数据仍由 app 决策。所有入口在主线程调用。 */
object ResidentNotifications {
    internal const val PLAYBACK_ID = 4201
    internal const val PROGRESS_ID = 4202
    private const val PLAYBACK_CHANNEL = "resident_playback"
    private const val PROGRESS_CHANNEL = "resident_withdrawal"
    internal val state = ResidentServiceState<Notification>()
    internal val playbackNotification: Notification?
        get() = state.content?.takeIf { it.mode == ResidentServiceMode.PLAYBACK }?.notification
    internal var startRequested = false
    internal var togglePlayback: (() -> Unit)? = null
    internal var onServiceStopped: (() -> Unit)? = null
    internal var playing = false
    internal var service: ResidentPlaybackService? = null

    fun canPost(context: Context, playback: Boolean): Boolean = residentAttempt("permission_and_channels") {
        channels(context)
        val id = if (playback) PLAYBACK_CHANNEL else PROGRESS_CHANNEL
        PushPermission.isGranted(context) &&
            context.getSystemService(NotificationManager::class.java).getNotificationChannel(id)?.importance != NotificationManager.IMPORTANCE_NONE
    }.getOrDefault(false)

    fun startPlayback(context: Context, notification: Notification, toggle: () -> Unit, stopped: () -> Unit): Boolean {
        if (!canPost(context, true)) { reportCannotPost(context); return false }
        hideProgress(context)
        state.set(ResidentServiceMode.PLAYBACK, notification)
        playing = true
        togglePlayback = toggle
        onServiceStopped = stopped
        if (ensureService(context)) return true
        clearPlayback()
        return false
    }

    private fun ensureService(context: Context): Boolean {
        service?.let { it.update(); return service === it }
        if (startRequested) return true
        return try {
            startRequested = true
            androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, ResidentPlaybackService::class.java))
            true
        } catch (error: RuntimeException) {
            startRequested = false
            PushDebugLogger("ResidentNotification").d("ResidentNotification: cannot start shared mediaPlayback service mode=${state.content?.mode}: ${error.message}")
            false
        }
    }

    fun updatePlayback(context: Context, notification: Notification, isPlaying: Boolean) {
        if (playbackNotification == null) return
        state.set(ResidentServiceMode.PLAYBACK, notification)
        playing = isPlaying
        service?.update()
    }

    fun endPlaybackSession(context: Context) {
        val stopped = onServiceStopped
        onServiceStopped = null // Player callbacks may synchronously re-enter notification cleanup.
        try {
            residentAttempt("playback_stopped_callback") { stopped?.invoke() }
        } finally {
            stopPlayback(context)
        }
    }

    fun stopPlayback(context: Context) {
        val removed = state.clear(ResidentServiceMode.PLAYBACK)
        clearPlayback()
        if (removed) service?.update()
        // A queued start must first promote itself, even if its content was already cleared.
        cancel(context, PLAYBACK_ID)
    }

    internal fun clearPlayback() {
        state.clear(ResidentServiceMode.PLAYBACK)
        togglePlayback = null
        onServiceStopped = null
        playing = false
    }

    internal fun clearSession() {
        val stopped = onServiceStopped
        clearPlayback()
        state.clear(ResidentServiceMode.PROGRESS)
        residentAttempt("playback_stopped_callback") { stopped?.invoke() }
    }

    internal fun postProgressFallback(context: Context, notification: Notification) {
        try {
            context.getSystemService(NotificationManager::class.java).notify(PROGRESS_ID, notification)
            NotificationTracking.residentShown(PROGRESS_ID, notification)
            PushDebugLogger("ResidentNotification").d("ResidentNotification: B foreground service unavailable; posted ordinary notification, retry on next refresh")
        } catch (error: RuntimeException) {
            PushDebugLogger("ResidentNotification").d("ResidentNotification: cannot post B fallback notification: ${error.message}")
        }
    }

    fun playback(
        context: Context, title: String, episode: String, open: PendingIntent,
        previous: PendingIntent?, next: PendingIntent?, isPlaying: Boolean,
        previousLabel: String, nextLabel: String, toggleLabel: String,
        cover: Bitmap? = null, positionMs: Long = 0, durationMs: Long = 0,
        toggleReturn: PendingIntent? = null,
    ): Notification {
        channels(context)
        // Completed playback returns directly to Activity; never launch it through a service.
        val toggle = toggleReturn ?: PendingIntent.getService(context, 4203,
            Intent(context, ResidentPlaybackService::class.java).setAction(ResidentPlaybackService.TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = base(context, PLAYBACK_CHANNEL, title, episode, open)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        fun content(layout: Int) = android.widget.RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.resident_title, title)
            setTextViewText(R.id.resident_episode, episode)
            setViewVisibility(R.id.resident_cover, if (cover == null) View.GONE else View.VISIBLE)
            if (cover != null) setImageViewBitmap(R.id.resident_cover, cover)
            if (layout == R.layout.resident_playback_expanded) {
                setTextViewText(R.id.resident_position, formatResidentTime(positionMs))
                setTextViewText(R.id.resident_duration, if (durationMs > 0) formatResidentTime(durationMs) else "--:--")
                setProgressBar(R.id.resident_timeline, 1000, residentProgress(positionMs, durationMs), false)
            }
            // Body taps belong to SystemUI so collapsed groups can expand. Only playback
            // controls need their own PendingIntent; the notification opens via contentIntent.
            setImageViewResource(R.id.resident_toggle, if (isPlaying) R.drawable.resident_ic_pause else R.drawable.resident_ic_play)
            setContentDescription(R.id.resident_previous, previousLabel)
            setContentDescription(R.id.resident_toggle, toggleLabel)
            setContentDescription(R.id.resident_next, nextLabel)
            setOnClickPendingIntent(R.id.resident_toggle, toggle)
            setBoolean(R.id.resident_previous, "setEnabled", previous != null)
            setBoolean(R.id.resident_next, "setEnabled", next != null)
            setInt(R.id.resident_previous, "setImageAlpha", if (previous == null) 70 else 255)
            setInt(R.id.resident_next, "setImageAlpha", if (next == null) 70 else 255)
            if (previous != null) setOnClickPendingIntent(R.id.resident_previous, previous)
            if (next != null) setOnClickPendingIntent(R.id.resident_next, next)
        }
        return builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(content(R.layout.resident_playback))
            .setCustomBigContentView(content(R.layout.resident_playback_expanded)).build()
    }

    fun showProgress(context: Context, title: String, text: CharSequence, open: PendingIntent, progress: Int) {
        if (!canPost(context, false)) { reportCannotPost(context); hideProgress(context); return }
        fun content(layout: Int) = android.widget.RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.resident_progress_text, text)
            setProgressBar(R.id.resident_progress_bar, 1000, progress.coerceIn(0, 1000), false)
            // Let SystemUI handle taps on collapsed groups. The notification's contentIntent
            // still opens the app when this notification is shown individually.
        }
        val notification = base(context, PROGRESS_CHANNEL, title, text.toString(), open)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(content(R.layout.resident_progress))
            .setCustomBigContentView(content(R.layout.resident_progress_expanded)).build()
        // B owns the shared service independently of any player. An old A cleanup must not stop it.
        if (playbackNotification != null) endPlaybackSession(context)
        state.set(ResidentServiceMode.PROGRESS, notification)
        if (!ensureService(context)) postProgressFallback(context, notification)
    }

    fun hideProgress(context: Context) {
        if (state.clear(ResidentServiceMode.PROGRESS)) service?.update()
        // Also cancel a notification retained by Android after the previous process died.
        cancel(context, PROGRESS_ID)
    }

    fun clearStale(context: Context) {
        cancel(context, PLAYBACK_ID)
        cancel(context, PROGRESS_ID)
    }

    internal fun reportCannotPost(context: Context) {
        NotificationTracking.permissionDenied(context, 4)
    }

    private fun cancel(context: Context, id: Int) {
        NotificationTracking.residentHidden(id)
        residentAttempt("cancel_notification") {
            context.getSystemService(NotificationManager::class.java).cancel(id)
        }
    }

    internal fun startupFallback(context: Context): Notification {
        channels(context)
        return NotificationCompat.Builder(context, PLAYBACK_CHANNEL)
            .setSmallIcon(R.drawable.push_ic_status)
            .setColor(ContextCompat.getColor(context, R.color.push_notification_accent))
            .setContentTitle(context.getString(R.string.resident_playback_channel)).build()
    }

    private fun base(context: Context, channel: String, title: String, text: String, open: PendingIntent) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.push_ic_status)
            .setColor(ContextCompat.getColor(context, R.color.push_notification_accent))
            .setContentTitle(title).setContentText(text).setContentIntent(open)
            .setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(true).setShowWhen(false)
            .setSilent(true).setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

    private fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(PLAYBACK_CHANNEL,
            context.getString(R.string.resident_playback_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        manager.createNotificationChannel(NotificationChannel(PROGRESS_CHANNEL,
            context.getString(R.string.resident_progress_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
    }
}

/** RemoteViews use a bounded scale rather than media milliseconds (which can exceed Int). */
internal fun residentProgress(position: Long, duration: Long): Int =
    if (duration <= 0) 0 else ((position.coerceAtLeast(0).toDouble() / duration) * 1000).toInt().coerceIn(0, 1000)

internal fun formatResidentTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}
