package com.kineticafeel.shortdrama.pushintegration

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.media3.common.Player
import com.kineticafeel.push.ResidentNotifications
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.ResidentNotificationConfig
import com.kineticafeel.shortdrama.config.ResidentNotificationMode
import net.corekit.core.log.CoreLogger

/** Screen owns the player; service only lives as long as that playback session. Main thread only. */
class ResidentPlaybackBinding(private val context: Context, private val player: Player) {
    var background = false
        private set
    private var eligible = false
    private var pendingReturn = false
    private var lastPresentation: List<Any>? = null
    private var title = ""
    private var dramaId = ""
    private var episode = 1
    private var episodeCount = 1
    private var labels = emptyList<String>()
    private var totalEpisodes = 1
    private var coverUrl = ""
    private var cover: Bitmap? = null
    private var coverTarget: CustomTarget<Bitmap>? = null
    private val handler = Handler(Looper.getMainLooper())
    private val progressTick = object : Runnable {
        override fun run() {
            if (!background) return
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    private fun loadCover(url: String) {
        if (url == coverUrl) return
        coverUrl = url
        coverTarget?.let { Glide.with(context).clear(it) }
        cover = null
        if (url.isBlank()) return
        val size = (50 * context.resources.displayMetrics.density).toInt().coerceAtLeast(50)
        val target = object : CustomTarget<Bitmap>(size, size) {
            override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                if (coverUrl != url) return
                cover = resource
                refresh()
            }
            override fun onLoadCleared(placeholder: Drawable?) { cover = null }
        }
        coverTarget = target
        Glide.with(context).asBitmap().load(url)
            .transform(CenterCrop(), RoundedCorners((8 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)))
            .into(target)
    }
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { refresh() }
    }

    fun attach() { player.addListener(listener) }
    fun detach() {
        foreground()
        player.removeListener(listener)
        coverTarget?.let { Glide.with(context).clear(it) }
        coverTarget = null
        coverUrl = ""
    }

    fun update(enabled: Boolean, dramaId: String, title: String, episode: Int, episodeCount: Int, totalEpisodes: Int, coverUrl: String, labels: List<String>) {
        eligible = enabled
        this.dramaId = dramaId
        this.title = title
        this.episode = episode
        this.episodeCount = episodeCount
        this.labels = labels
        this.totalEpisodes = totalEpisodes
        loadCover(coverUrl)
        if (background && !enabled) {
            player.pause()
            foreground()
        } else refresh()
    }

    fun enterBackground(inPip: Boolean): Boolean {
        if (!eligible || inPip || !player.isPlaying || labels.isEmpty()) return false
        val notification = residentUpdateAttempt { notification() }.onFailure {
            CoreLogger.w("ResidentNotification: A notification build failed", it)
        }.getOrNull() ?: return false
        background = true
        lastPresentation = null
        val started = ResidentNotifications.startPlayback(context, notification, toggle = toggle@{
            // A tap on an old notification can race the final player event. Refresh its
            // Activity action instead of restarting the finished episode in the background.
            val control = playbackControl()
            if (control == ResidentPlaybackControl.RETURN_TO_APP) {
                CoreLogger.d("ResidentNotification: A ignored stale toggle after episode ended")
                lastPresentation = null
                refresh()
                return@toggle
            }
            applyResidentPlaybackControl(player, control)
            CoreLogger.d("ResidentNotification: A control=$control state=${player.playbackState} playing=${player.isPlaying}")
            refresh()
        }, stopped = {
            try {
                player.pause()
            } finally {
                background = false
                handler.removeCallbacks(progressTick)
                ResidentNotificationRouting.onForegroundPlayback()
            }
        })
        if (!started) { background = false; return false }
        handler.removeCallbacks(progressTick)
        handler.postDelayed(progressTick, 1000)
        pendingReturn = true
        ResidentNotificationRouting.onBackgroundPlayback()
        refresh()
        CoreLogger.d("ResidentNotification: A background drama=$dramaId episode=$episode")
        return true
    }

    /** Returns true for a session whose explicit pause state must be preserved on resume. */
    fun foreground(): Boolean {
        handler.removeCallbacks(progressTick)
        val wasBackground = background
        val handledReturn = pendingReturn
        if (wasBackground || handledReturn) ResidentNotificationRouting.onForegroundPlayback()
        pendingReturn = false
        lastPresentation = null
        if (wasBackground) {
            background = false
            ResidentNotifications.stopPlayback(context)
            CoreLogger.d("ResidentNotification: A removed on foreground")
        }
        return wasBackground || handledReturn
    }

    private fun playbackControl() = residentPlaybackControl(player.playbackState, player.playWhenReady, player.playerError != null)

    private fun refresh() {
        residentUpdateAttempt { refreshNotification() }.onFailure {
            CoreLogger.w("ResidentNotification: A refresh failed; stopping background playback", it)
            ResidentNotifications.endPlaybackSession(context)
        }
    }

    private fun refreshNotification() {
        if (!background || labels.isEmpty()) return
        // Intent to play may remain true after errors, during buffering or audio-focus suppression.
        // Only actual playback cancels the service's inactivity deadline.
        val playing = player.isPlaying
        val presentation = listOf(title, dramaId, episode, episodeCount, totalEpisodes, labels, playing, playbackControl(), cover ?: "", player.currentPosition / 1000, player.duration / 1000)
        if (presentation == lastPresentation) return
        lastPresentation = presentation
        ResidentNotifications.updatePlayback(context, notification(), playing)
    }

    private fun notification(): android.app.Notification {
        val control = playbackControl()
        val returnAction = residentPlaybackReturnAction(player.playbackState == Player.STATE_ENDED, episode, totalEpisodes)
        return ResidentNotifications.playback(
            context = context, title = title, episode = labels[0],
            cover = cover, positionMs = player.currentPosition, durationMs = player.duration,
            open = ResidentNotificationRouting.pendingIntent(context, ResidentAction.OPEN, dramaId, episode, title = title, text = labels[0]),
            previous = if (episode > 1) ResidentNotificationRouting.pendingIntent(context, ResidentAction.PREVIOUS, dramaId, episode, title = title, text = labels[0]) else null,
            next = if (episode < episodeCount) ResidentNotificationRouting.pendingIntent(context, ResidentAction.NEXT, dramaId, episode, title = title, text = labels[0]) else null,
            isPlaying = control == ResidentPlaybackControl.PAUSE,
            previousLabel = labels[1], nextLabel = labels[2],
            toggleLabel = when {
                returnAction == ResidentAction.NEXT -> labels[2]
                control == ResidentPlaybackControl.PAUSE -> labels[3]
                else -> labels[4]
            },
            toggleReturn = returnAction?.let { ResidentNotificationRouting.pendingIntent(context, it, dramaId, episode, title = title, text = labels[0]) },
        )
    }
}

internal enum class ResidentPlaybackControl { PAUSE, PLAY, RETRY, RETURN_TO_APP }

internal fun residentPlaybackControl(state: Int, playWhenReady: Boolean, failed: Boolean): ResidentPlaybackControl = when {
    state == Player.STATE_ENDED -> ResidentPlaybackControl.RETURN_TO_APP
    failed || state == Player.STATE_IDLE -> ResidentPlaybackControl.RETRY
    playWhenReady -> ResidentPlaybackControl.PAUSE
    else -> ResidentPlaybackControl.PLAY
}

internal fun applyResidentPlaybackControl(player: Player, control: ResidentPlaybackControl) {
    when (control) {
        ResidentPlaybackControl.PAUSE -> player.pause()
        ResidentPlaybackControl.PLAY -> player.play()
        ResidentPlaybackControl.RETRY -> {
            // prepare() keeps the current media/position and restarts loading after STATE_IDLE/error.
            player.prepare()
            player.play()
        }
        ResidentPlaybackControl.RETURN_TO_APP -> Unit
    }
}

/** Only unfinished playback may toggle inside the background service. */
internal fun residentPlaybackReturnAction(ended: Boolean, episode: Int, totalEpisodes: Int): ResidentAction? = when {
    !ended -> null
    episode < totalEpisodes -> ResidentAction.NEXT
    else -> ResidentAction.OPEN
}

@Composable
fun rememberResidentPlaybackBinding(player: Player, dramaId: String, title: String, episode: Int, episodeCount: Int, allowed: Boolean = true, coverUrl: String = "", totalEpisodes: Int = episodeCount): ResidentPlaybackBinding {
    val context = LocalContext.current.applicationContext
    val mode by ResidentNotificationConfig.mode.collectAsState()
    val binding = remember(player) { ResidentPlaybackBinding(context, player) }
    val labels = listOf(stringResource(R.string.resident_episode, episode, totalEpisodes),
        stringResource(R.string.resident_previous), stringResource(R.string.resident_next),
        stringResource(R.string.cd_pause), stringResource(R.string.cd_play))
    SideEffect { binding.update(mode == ResidentNotificationMode.A && allowed, dramaId, title, episode, episodeCount, totalEpisodes, coverUrl, labels) }
    DisposableEffect(binding) {
        binding.attach()
        onDispose { binding.detach() }
    }
    return binding
}
