package com.kineticafeel.shortdrama.ui.screens.player

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.media3.common.Player
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.EngagementRepository
import com.kineticafeel.shortdrama.data.Episode
import kotlinx.coroutines.delay
import com.kineticafeel.shortdrama.data.formatDramaCount

data class DramaEngagementUi(
    val favorited: Boolean,
    val liked: Boolean,
    val favorites: String,
    val likes: String,
    val toggleFavorite: () -> Unit,
    val toggleLike: () -> Unit,
)

@Composable
fun rememberDramaEngagement(
    drama: Drama,
    episode: Episode,
    localFavorite: Boolean,
    legacyLiked: Boolean,
): DramaEngagementUi {
    val context = LocalContext.current
    val repo = remember(context) { EngagementRepository.get(context) }
    return key(drama.id, episode.index) {
        val favorite by remember(drama.id) { repo.observeFavorite(drama.id) }.collectAsState(initial = null)
        val like by remember(drama.id, episode.index) { repo.observeLike(drama.id, episode.index) }.collectAsState(initial = null)
        val favorited = favorite?.selected ?: (localFavorite || drama.isFavorited == true)
        val liked = legacyLiked || (like?.selected ?: (episode.isLiked == true))
        DramaEngagementUi(
            favorited, liked,
            formatDramaCount(favorite?.count ?: drama.favoriteCount),
            formatDramaCount(like?.count ?: episode.likeCount),
            toggleFavorite = { repo.launchFavorite(drama, favorited) },
            toggleLike = { repo.launchLike(drama, episode, liked) },
        )
    }
}

/** Wall time spent actually playing, independent of seeks, resume position and playback speed. */
internal class EffectivePlayTracker(private val thresholdMillis: Long = 3_000L) {
    private var lastTime: Long? = null
    private var eligible = false
    private var elapsed = 0L
    private var reported = false

    fun update(now: Long, playing: Boolean): Boolean {
        val previous = lastTime
        if (previous != null && eligible) elapsed += (now - previous).coerceAtLeast(0)
        lastTime = now
        eligible = playing
        if (!reported && elapsed >= thresholdMillis) {
            reported = true
            return true
        }
        return false
    }
}

/** One report per episode visit. Pause, buffering, subtitle refresh and network retry don't reset it. */
@Composable
fun EffectivePlayReportEffect(player: Player, dramaId: String, episode: Episode, enabled: Boolean, inPip: Boolean) {
    val context = LocalContext.current
    val repo = remember(context) { EngagementRepository.get(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val tracker = remember(player, dramaId, episode.index) { EffectivePlayTracker() }
    val currentEpisode by rememberUpdatedState(episode)
    val allowed by rememberUpdatedState(enabled)
    val pip by rememberUpdatedState(inPip)
    val sample = remember(player, dramaId, episode.index, lifecycle, tracker) {
        {
            val active = allowed && player.isPlaying &&
                (pip || lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            if (tracker.update(SystemClock.elapsedRealtime(), active)) repo.reportPlay(dramaId, currentEpisode)
        }
    }
    DisposableEffect(player, tracker, lifecycle) {
        val boundEpisode = episode
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { sample() }
        }
        val observer = LifecycleEventObserver { _, _ -> sample() }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        sample()
        onDispose {
            tracker.update(SystemClock.elapsedRealtime(), false).also { report ->
                if (report) repo.reportPlay(dramaId, boundEpisode)
            }
            player.removeListener(listener)
            lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(tracker, enabled, inPip) {
        while (true) { sample(); delay(250) }
    }
}
