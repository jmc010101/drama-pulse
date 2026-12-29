package com.kineticafeel.shortdrama.ui.screens.player

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.LocalMoneyEnabled
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.Episode
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.EpisodePlaybackObservation
import com.kineticafeel.shortdrama.data.economy.PlaybackProgressRecorder
import com.kineticafeel.shortdrama.data.economy.PlaybackSlice
import com.kineticafeel.shortdrama.data.economy.RewardCenter
import com.kineticafeel.shortdrama.data.economy.WatchRingState
import com.kineticafeel.shortdrama.ui.components.LocalRewardClaimFlow
import com.kineticafeel.shortdrama.ui.components.RewardAd
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

internal data class WatchRewardState(
    val elapsedMillis: Long,
    val durationMillis: Long,
    val round: Long,
    val coins: Long?,
    private val claimReward: (Long?, Boolean, Boolean) -> Unit,
) {
    val ready: Boolean get() = durationMillis > 0 && elapsedMillis >= durationMillis
    fun claim(shownAmount: Long?, resumeAfter: Boolean, existingInterstitial: Boolean = false) =
        claimReward(shownAmount, resumeAfter, existingInterstitial)
}

@Composable
internal fun playbackRewards(
    player: Player,
    drama: Drama,
    episode: Episode?,
    enabled: Boolean,
    inPip: Boolean,
    totalEpisodes: Int = drama.episodes,
    onRingCommitted: () -> Unit = {},
    onContentCompleted: () -> Unit = {},
): WatchRewardState {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val market = LocalCurrencyController.current.market
    val config by CoinEconomyConfigManager.config.collectAsState()
    val moneyEnabled = LocalMoneyEnabled.current
    val rewards = remember(context) { RewardCenter.get(context) }
    val recorder = remember(context) { PlaybackProgressRecorder.get(context) }
    val latestOnContentCompleted by rememberUpdatedState(onContentCompleted)
    val ring by rewards.ring.collectAsState(WatchRingState())
    val flow = LocalRewardClaimFlow.current
    val duration = config?.watchRingDurationMillis ?: 0L
    val enabledPool = config?.cashPool?.let { it.enabled && it.poolAmount(market.key) != null } == true

    // 监听 Media3 的实际播放状态，跳转单独结算旧片段，已提交的样本不受页面切换影响。
    LaunchedEffect(player, drama.id, episode?.id, episode?.index, episode?.videoUrl, enabled, inPip, moneyEnabled, market, enabledPool, duration, totalEpisodes) {
        val boundEpisode = episode ?: return@LaunchedEffect
        if (!enabled || inPip) return@LaunchedEffect
        val session = PlaybackProgressRecorder.Session(
            dramaId = drama.id,
            episodeIndex = boundEpisode.index,
            totalEpisodes = totalEpisodes,
            market = market,
            ringDurationMillis = if (moneyEnabled) duration else 0L,
            cashPoolEnabled = moneyEnabled && enabledPool,
            onContentCompleted = { latestOnContentCompleted() },
        )
        val tracker = PlaybackRewardSampler()
        var speed = player.playbackParameters.speed
        var lastDuration = 0L
        fun isBoundContent() = !player.isPlayingAd &&
            player.currentMediaItem?.mediaId == boundEpisode.playbackMediaId(drama.id) &&
            player.currentMediaItem?.localConfiguration?.uri?.toString() == boundEpisode.videoUrl
        fun isPlayingContent() = player.isPlaying && player.playbackState == Player.STATE_READY &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

        fun submit(sample: PlaybackSample?, naturalEndPositionMillis: Long? = null) {
            val mediaDuration = player.duration.coerceAtLeast(0)
            if (sample != null || naturalEndPositionMillis != null || mediaDuration != lastDuration) {
                lastDuration = mediaDuration
                recorder.submit(session, EpisodePlaybackObservation(
                    slice = sample?.let { PlaybackSlice(it.from, it.to, it.elapsed) },
                    durationMillis = mediaDuration,
                    atMillis = System.currentTimeMillis(),
                    naturalEndPositionMillis = naturalEndPositionMillis,
                ))
            }
        }
        fun observe(stop: Boolean = false) {
            if (!isBoundContent()) {
                tracker.reset()
                lastDuration = 0L
                return
            }
            val now = SystemClock.elapsedRealtime()
            val position = player.currentPosition
            if (player.playbackState == Player.STATE_ENDED) {
                val end = tracker.finish(now, position, speed)
                submit(end.sample, end.naturalEndPositionMillis)
            } else {
                submit(tracker.sample(now, position, speed, !stop && isPlayingContent()))
            }
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_TIMELINE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)) {
                    observe()
                }
            }
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                observe()
                speed = playbackParameters.speed
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK && isBoundContent() &&
                    oldPosition.mediaItem?.mediaId == newPosition.mediaItem?.mediaId &&
                    oldPosition.mediaItemIndex == newPosition.mediaItemIndex
                ) {
                    submit(tracker.seek(SystemClock.elapsedRealtime(), oldPosition.positionMs, newPosition.positionMs,
                        speed, isPlayingContent()))
                } else {
                    tracker.reset()
                    lastDuration = 0L
                }
            }
        }
        val observer = LifecycleEventObserver { _, _ -> observe() }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        try {
            while (true) {
                observe()
                delay(1_000L)
            }
        } finally {
            observe(stop = true)
            player.removeListener(listener)
            lifecycle.removeObserver(observer)
        }
    }

    return WatchRewardState(ring.elapsedMillis, duration, ring.round, config?.rewards?.watchRing) { shownAmount, resumeAfter, existingInterstitial ->
        val amount = shownAmount ?: config?.rewards?.watchRing
        if (amount != null && ring.elapsedMillis >= duration && duration > 0L) {
            var resume = resumeAfter
            flow?.claim("ring:${ring.round}", market, RewardAd.REQUIRED_INTERSTITIAL,
                existingInterstitial = existingInterstitial,
                onStarted = { resume = resume || player.isPlaying; player.pause() },
                onFinished = {
                    if (resume && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)) player.play()
                },
            ) {
                rewards.grantRing(ring.round, amount, duration, System.currentTimeMillis(), market)?.also {
                    onRingCommitted()
                }
            }
        }
    }
}

internal data class PlaybackSample(val from: Long, val to: Long, val elapsed: Long)

internal data class PlaybackEnd(val sample: PlaybackSample?, val naturalEndPositionMillis: Long?)

internal class PlaybackRewardSampler {
    private var previous: Pair<Long, Long>? = null
    private var lastPlayedPosition: Long? = null
    private var elapsedInRun = 0L
    private var mediaTimeInRun = 0.0
    private var creditedInRun = 0L

    fun reset() {
        previous = null
        lastPlayedPosition = null
        resetTiming()
    }

    private fun resetTiming() {
        elapsedInRun = 0L
        mediaTimeInRun = 0.0
        creditedInRun = 0L
    }

    fun seek(now: Long, oldPosition: Long, newPosition: Long, speed: Float, playing: Boolean): PlaybackSample? {
        val beforeSeek = sample(now, oldPosition, speed, playing = false)
        reset()
        sample(now, newPosition, speed, playing)
        return beforeSeek
    }

    /** 只在播放器自然结束且连续播放实际到达末端时提供片尾证据。 */
    fun finish(now: Long, position: Long, speed: Float): PlaybackEnd {
        val sample = sample(now, position, speed, playing = false)
        val naturalEnd = lastPlayedPosition.takeIf { it == position && position > 0 }
        reset()
        return PlaybackEnd(sample, naturalEnd)
    }

    fun sample(now: Long, position: Long, speed: Float, playing: Boolean): PlaybackSample? {
        val prior = previous
        // 播放器回调与定时采样可能读到同一位置。保留起点，下一次前进时统一结算。
        if (playing && prior?.second == position) return null
        previous = if (playing) now to position else null
        // 暂停或自然结束时结清前一个播放区间，本次采样后停止计时。
        if (prior == null) {
            resetTiming()
            if (lastPlayedPosition != position) lastPlayedPosition = null
            return null
        }
        val elapsed = now - prior.first
        val advanced = position - prior.second
        // 超过播放器速度允许的移动视为跳转，不为未实际看过的区间计时。
        if (advanced < 0 || advanced > elapsed * speed + 250) {
            resetTiming()
            lastPlayedPosition = null
            return null
        }
        if (elapsed < 0 || advanced == 0L || prior.second < 0) return null
        // 同一毫秒的片尾可以结清连续播放中尚未入账的时间，刚起播或跳转后不能凭空计时。
        if (elapsed == 0L && elapsedInRun == 0L) return null
        lastPlayedPosition = position
        // 连续段统一取实际耗时和按倍速换算的媒体时长的较小值，允许相邻采样误差抵消。
        elapsedInRun += elapsed
        mediaTimeInRun += advanced.toDouble() / speed
        val total = minOf(elapsedInRun, mediaTimeInRun.roundToLong())
        val playedMillis = total - creditedInRun
        creditedInRun = total
        if (playedMillis == 0L) return null
        return PlaybackSample(prior.second, position, playedMillis)
    }
}
