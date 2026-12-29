package com.kineticafeel.shortdrama.ui.screens.player

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay

/** Health sampling stays on Main; IO and cancellation are owned by the shared scheduler. */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoPreloadEffect(
    session: VideoPreloadCache.Session,
    player: ExoPlayer,
    targetUrl: String,
    maxBytes: Long,
    firstFrameRendered: Boolean,
    enabled: Boolean = true,
    inPip: Boolean,
    adShowing: Boolean,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val processLifecycle = remember { ProcessLifecycleOwner.get().lifecycle }
    var appForeground by remember { mutableStateOf(processLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var budget by remember(session) { mutableLongStateOf(0L) }
    DisposableEffect(lifecycle, processLifecycle, session) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        val processObserver = LifecycleEventObserver { _, _ ->
            appForeground = processLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycle.addObserver(observer)
        processLifecycle.addObserver(processObserver)
        onDispose {
            lifecycle.removeObserver(observer)
            processLifecycle.removeObserver(processObserver)
            session.updateHealth(visible = false, safe = false)
        }
    }
    // Ads retain the warm-up opportunity; an actual backgrounded screen stops unless in PiP.
    val visible = VideoPreloadPolicy.isVisible(enabled, foreground, appForeground, inPip, adShowing)
    LaunchedEffect(session, player, visible, firstFrameRendered, maxBytes) {
        try {
            while (true) {
                val fullyBuffered = player.duration > 0 && player.bufferedPosition >= player.duration
                budget = if (visible && firstFrameRendered) VideoPreloadPolicy.budget(
                    bufferedMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0),
                    speed = player.playbackParameters.speed,
                    buffering = player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_ENDED,
                    fullyBuffered = fullyBuffered,
                    maxBytes = maxBytes,
                    previousBudget = budget,
                ) else 0L
                session.updateHealth(visible, safe = budget > 0)
                delay(250)
            }
        } finally {
            session.updateHealth(visible = false, safe = false)
        }
    }
    LaunchedEffect(session, targetUrl, budget, visible) {
        if (!visible || budget <= 0 || targetUrl.isBlank()) return@LaunchedEffect
        // Debounce quick swipes and health transitions; retry yielded work after other playback settles.
        delay(350)
        while (true) {
            session.preload(targetUrl, budget)
            delay(1_000)
        }
    }
}
