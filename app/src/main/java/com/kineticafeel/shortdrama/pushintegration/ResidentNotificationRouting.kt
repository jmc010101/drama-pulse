package com.kineticafeel.shortdrama.pushintegration

import com.kineticafeel.push.NotificationTracking
import com.kineticafeel.push.NotificationTrackingValues
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.kineticafeel.shortdrama.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.corekit.core.log.CoreLogger
import java.util.UUID

enum class ResidentAction { OPEN, PREVIOUS, NEXT, OPEN_APP }
data class ResidentOpenRequest(val id: String, val action: ResidentAction, val dramaId: String, val episode: Int)

/** Activity PendingIntents avoid notification trampolines; toggling playback stays in the service. */
object ResidentNotificationRouting {
    private const val EXTRA_ACTION = "resident_action"
    private const val EXTRA_DRAMA = "resident_drama"
    private const val EXTRA_EPISODE = "resident_episode"
    private val pending = MutableStateFlow<ResidentOpenRequest?>(null)
    val request = pending.asStateFlow()
    private var suppressReturn = false
    private var backgroundPlayback = false

    fun pendingIntent(context: Context, action: ResidentAction, dramaId: String = "", episode: Int = 1, title: String = "", text: String = ""): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .setData(Uri.Builder().scheme("resident").authority(action.name).appendPath(dramaId).build())
            .putExtra(EXTRA_ACTION, action.name).putExtra(EXTRA_DRAMA, dramaId).putExtra(EXTRA_EPISODE, episode)
        NotificationTracking.attach(intent, NotificationTrackingValues.resident(title, text))
        return PendingIntent.getActivity(context, 4300 + action.ordinal, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun consumeIntent(context: Context, intent: Intent?, suppressHotStart: Boolean = true) {
        val rawAction = intent?.getStringExtra(EXTRA_ACTION)
        // Previously posted B notifications used WITHDRAW; they now only bring the app forward too.
        val action = if (rawAction == "WITHDRAW") ResidentAction.OPEN_APP
            else ResidentAction.entries.firstOrNull { it.name == rawAction } ?: return
        val dramaId = intent?.getStringExtra(EXTRA_DRAMA).orEmpty()
        val episode = intent?.getIntExtra(EXTRA_EPISODE, 1)?.coerceAtLeast(1) ?: 1
        intent?.removeExtra(EXTRA_ACTION)
        if (action != ResidentAction.OPEN_APP && dramaId.isBlank()) return
        intent?.let { NotificationTracking.opened(it, NotificationTrackingValues.resident("", "")) }
        suppressReturn = suppressHotStart
        if (action == ResidentAction.OPEN_APP) {
            pending.value = null
            CoreLogger.d("ResidentNotification: open action=OPEN_APP; keep current page and B notification/service; suppressHotStart=$suppressHotStart")
            return
        }
        pending.value = ResidentOpenRequest(UUID.randomUUID().toString(), action, dramaId, episode)
        CoreLogger.d("ResidentNotification: open action=$action drama=$dramaId episode=$episode; skip hot-start ad")
    }

    fun onBackgroundPlayback() { backgroundPlayback = true; suppressReturn = true }
    fun onForegroundPlayback() { backgroundPlayback = false }
    // A quick round trip may never reach Process ON_STOP/ON_RESUME. Re-arm only for
    // the new background session, so an old exemption cannot leak into a later return.
    fun onProcessStopped() { suppressReturn = backgroundPlayback }
    fun consumeReturnSuppression(): Boolean = suppressReturn.also { suppressReturn = false }
    fun consume(request: ResidentOpenRequest) { if (pending.value?.id == request.id) pending.value = null }
}

internal fun residentEpisodeTarget(request: ResidentOpenRequest, availableEpisodes: Int): Int {
    val offset = when (request.action) {
        ResidentAction.PREVIOUS -> -1
        ResidentAction.NEXT -> 1
        else -> 0
    }
    return (request.episode.toLong() + offset).coerceIn(1L, availableEpisodes.coerceAtLeast(1).toLong()).toInt()
}
