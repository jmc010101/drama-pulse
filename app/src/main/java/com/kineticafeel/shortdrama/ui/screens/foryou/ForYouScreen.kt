package com.kineticafeel.shortdrama.ui.screens.foryou

import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.withResumed
import androidx.media3.common.AudioAttributes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.showInterstitial
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.config.LocalMoneyEnabled
import com.kineticafeel.shortdrama.config.PlaybackSpeedDebugSettings
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.data.Episode
import com.kineticafeel.shortdrama.data.EpisodePlaybackProgress
import com.kineticafeel.shortdrama.data.PlaybackRepository
import com.kineticafeel.shortdrama.data.refreshForYouDramas
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.dramaLocale
import com.kineticafeel.shortdrama.pushintegration.rememberResidentPlaybackBinding
import com.kineticafeel.shortdrama.ui.components.DramaCover
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.navigation.LocalFullscreenAdShowing
import com.kineticafeel.shortdrama.ui.navigation.LocalOverlayVisible
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.pip.LocalPipEnabledState
import com.kineticafeel.shortdrama.ui.pip.PipPlaybackLifecycle
import com.kineticafeel.shortdrama.ui.pip.ensurePipAvailable
import com.kineticafeel.shortdrama.ui.pip.enterPip
import com.kineticafeel.shortdrama.ui.pip.findActivity
import com.kineticafeel.shortdrama.ui.pip.isInPip
import com.kineticafeel.shortdrama.ui.pip.launchPipFromSwitch
import com.kineticafeel.shortdrama.ui.pip.rememberIsInPipMode
import com.kineticafeel.shortdrama.ui.pip.setPipAutoEnterEnabled
import com.kineticafeel.shortdrama.ui.screens.player.ActionRail
import com.kineticafeel.shortdrama.ui.screens.player.DraggableRewardBadge
import com.kineticafeel.shortdrama.ui.screens.player.EffectivePlayReportEffect
import com.kineticafeel.shortdrama.ui.screens.player.LocalQualityState
import com.kineticafeel.shortdrama.ui.screens.player.LocalSubtitleEnabledState
import com.kineticafeel.shortdrama.ui.screens.player.MoreSheet
import com.kineticafeel.shortdrama.ui.screens.player.PlayerProgressBar
import com.kineticafeel.shortdrama.ui.screens.player.PlayerSheet
import com.kineticafeel.shortdrama.ui.screens.player.PlayerSubtitleOverlay
import com.kineticafeel.shortdrama.ui.screens.player.PlayerTitlePanel
import com.kineticafeel.shortdrama.ui.screens.player.QualitySheet
import com.kineticafeel.shortdrama.ui.screens.player.SpeedSheet
import com.kineticafeel.shortdrama.ui.screens.player.VideoPreloadCache
import com.kineticafeel.shortdrama.ui.screens.player.VideoPreloadEffect
import com.kineticafeel.shortdrama.ui.screens.player.VideoPreloadOwner
import com.kineticafeel.shortdrama.ui.screens.player.applyShortDramaSubtitleStyle
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.screens.player.playbackRewards
import com.kineticafeel.shortdrama.ui.screens.player.rememberDramaEngagement
import com.kineticafeel.shortdrama.ui.screens.player.toMediaItem
import com.kineticafeel.shortdrama.ui.screens.player.toSubtitleText
import com.kineticafeel.shortdrama.ui.theme.PlayerScrimBottom
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FOR_YOU_FEED_PAGE_SIZE = 20
private const val FOR_YOU_FEED_PREFETCH_DISTANCE = 5
private const val FOR_YOU_INTERSTITIAL_SWIPE_INTERVAL = 3
private const val FOR_YOU_NEXT_DRAMA_PRELOAD_BYTES = 2L * 1024L * 1024L

/**
 * 「For u」推荐流（复刻设计稿 1244-725）。
 *
 * 本质是播放页的沉浸式播放面（抖音式上下滑），但滑动的是【不同短剧】的推荐，而非某一部的剧集：
 *  - 复用播放页组件：右侧 [ActionRail]（含现金倒计时徽标）、底部 [PlayerTitlePanel]、[PlayerProgressBar]、
 *    点击切换播放/暂停、更多弹框（[MoreSheet] 等）。
 *  - 单部短剧在推荐流内播完当前集后，会自动续到下一集；手动上下滑仍切换不同短剧。
 *  - 底部多一个「Watch Full」按钮 → 进入该剧播放页。
 *  - 处于 Tab 框架内，底部 Tab 栏常驻；被全屏 overlay 盖住（[LocalOverlayVisible]）时暂停，避免音轨叠加。
 *
 * 收藏 / 点赞复用 [PlaybackRepository]，按「当前所在剧」读写。
 */
@Composable
fun ForYouScreen() {
    val context = LocalContext.current
    val appLanguageTag = LocalAppLanguage.current.dramaLocale()
    val tabVisible = LocalTabVisible.current
    val dramaRepo = remember(context) { DramaRepository.get(context) }
    val contentChannel by DramaContentChannelController.channel.collectAsState()
    var dramas by remember(appLanguageTag, contentChannel) { mutableStateOf<List<Drama>>(emptyList()) }
    var visibleDramaId by remember(appLanguageTag, contentChannel) { mutableStateOf<String?>(null) }
    var recommendationIds by remember(appLanguageTag, contentChannel) { mutableStateOf<Set<String>>(emptySet()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var feedFinished by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var retryTick by remember { mutableIntStateOf(0) }

    TrackReelPerksPage(ReelPerksAnalytics.Page.FOR_YOU, visible = tabVisible)

    suspend fun loadMoreFeed() {
        if (loading || refreshing || loadingMore || feedFinished || dramas.isEmpty()) return
        loadingMore = true
        runCatching {
            val existingIds = dramas.mapTo(mutableSetOf()) { it.id }
            val requestedCursors = mutableSetOf<String?>()
            do {
                val cursor = nextCursor
                requestedCursors.add(cursor)
                val page = dramaRepo.forYouFeedPage(
                    limit = FOR_YOU_FEED_PAGE_SIZE,
                    cursor = cursor,
                    locale = appLanguageTag,
                )
                val fresh = page.dramas.filter { existingIds.add(it.id) }
                dramas = dramas + fresh
                nextCursor = page.nextCursor
                feedFinished = page.nextCursor.isNullOrBlank() || page.nextCursor in requestedCursors
                // A page containing only already-inserted recommendations must not end pagination.
            } while (fresh.isEmpty() && !feedFinished)
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            if (dramas.isEmpty()) loadFailed = true
        }
        loadingMore = false
    }

    LaunchedEffect(retryTick, appLanguageTag, contentChannel) {
        refreshing = true
        loading = dramas.isEmpty()
        loadFailed = false
        nextCursor = null
        feedFinished = true
        loadingMore = false
        // Resolve the initial order before starting cached playback, so recommendations can lead.
        val cachedPage = dramaRepo.cachedForYouFeedPage(limit = FOR_YOU_FEED_PAGE_SIZE, locale = appLanguageTag)
        runCatching {
            dramaRepo.forYouInitialPage(
                limit = FOR_YOU_FEED_PAGE_SIZE,
                locale = appLanguageTag,
            )
        }.onSuccess { initial ->
            val page = initial.feed
            dramas = refreshForYouDramas(dramas, visibleDramaId, page.dramas)
            recommendationIds = (recommendationIds + initial.recommendationIds).intersect(dramas.map { it.id }.toSet())
            nextCursor = page.nextCursor
            // Recommended items can overlap an entire Feed page; the cursor still has more data.
            feedFinished = page.nextCursor.isNullOrBlank()
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            if (dramas.isEmpty()) {
                dramas = cachedPage?.dramas.orEmpty()
                recommendationIds = emptySet()
            }
            loadFailed = true
        }
        loading = false
        refreshing = false
    }

    if (dramas.isEmpty()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (loading && !loadFailed) CircularProgressIndicator(color = Color.White)
            else ForYouRetryBox(
                message = stringResource(if (loadFailed) R.string.drama_load_failed else R.string.list_empty),
                onRetry = { retryTick++ },
            )
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
        ForYouPager(
            dramas = dramas,
            onLoadMore = { loadMoreFeed() },
            refreshing = refreshing,
            onDramaUnavailable = { id -> dramas = dramas.filterNot { it.id == id } },
            onVisibleDrama = { visibleDramaId = it },
            recommendationIds = recommendationIds,
        )
        if (loadFailed && !refreshing) {
            Box(Modifier.align(Alignment.TopCenter)) {
                ForYouRetryBox(message = stringResource(R.string.drama_load_failed), onRetry = { retryTick++ })
            }
        }
    }
}

@Composable
private fun ForYouRetryBox(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = message, color = Color.White, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.retry),
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(100))
                .background(Color(0x1AFFFFFF))
                .noRippleClickable(onClick = onRetry)
                .padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ForYouPager(
    dramas: List<Drama>,
    onLoadMore: suspend () -> Unit,
    refreshing: Boolean,
    onDramaUnavailable: (String) -> Unit,
    onVisibleDrama: (String) -> Unit,
    recommendationIds: Set<String>,
) {
    val context = LocalContext.current
    val activityContext = LocalView.current.context
    val swipeAdActivity = remember(context) { context.findActivity() as? FragmentActivity }
    val appLanguageTag = LocalAppLanguage.current.tag
    val navigator = LocalAppNavigator.current
    val overlayVisible = LocalOverlayVisible.current
    val tabVisible = LocalTabVisible.current
    val fullscreenAdShowing = LocalFullscreenAdShowing.current

    val dramaRepo = remember(context) { DramaRepository.get(context) }
    val repo = remember { PlaybackRepository.create(context) }
    val persistScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    val uiScope = rememberCoroutineScope()

    val cacheSession = remember { VideoPreloadCache.session(context, VideoPreloadOwner.FOR_YOU) }
    val mediaSourceFactory = remember { cacheSession.mediaSourceFactory() }
    val exo = remember {
        ExoPlayer.Builder(context, mediaSourceFactory).build().apply {
            addListener(cacheSession.listener)
            // Media3 manages CPU/Wi-Fi locks while playing/buffering and releases them on pause/error/release.
            setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            exo.release()
            cacheSession.release()
        }
    }

    val pagerState = rememberPagerState(initialPage = 0) { dramas.size }
    val settled = pagerState.settledPage.coerceIn(0, dramas.size - 1)
    val currentDrama = dramas[settled]
    LaunchedEffect(currentDrama.id) { onVisibleDrama(currentDrama.id) }
    val currentDramaForStorage = dramaRepo.cachedDrama(currentDrama.id) ?: currentDrama
    var previousSettled by remember { mutableStateOf<Int?>(null) }
    var swipeCountSinceLastInterstitial by rememberSaveable { mutableIntStateOf(0) }
    var swipeInterstitialShowing by remember { mutableStateOf(false) }
    var watchFullOpening by remember { mutableStateOf(false) }
    val playbackAllowed =
        tabVisible && !overlayVisible && !swipeInterstitialShowing && !watchFullOpening && !fullscreenAdShowing

    LaunchedEffect(overlayVisible) {
        if (!overlayVisible) watchFullOpening = false
    }

    LaunchedEffect(settled, currentDrama.id) {
        val previous = previousSettled
        if (previous != null && previous != settled) {
            ReelPerksAnalytics.forYouSwipe(
                toDramaId = currentDrama.id,
                direction = if (settled > previous) "up" else "down",
            )
            val nextSwipeCount = swipeCountSinceLastInterstitial + 1
            if (nextSwipeCount >= FOR_YOU_INTERSTITIAL_SWIPE_INTERVAL) {
                swipeCountSinceLastInterstitial = 0
                if (!swipeInterstitialShowing) {
                    swipeInterstitialShowing = true
                    uiScope.launch {
                        exo.pause()
                        try {
                            showInterstitial(swipeAdActivity, AdPositions.FOR_YOU_SWIPE)
                        } finally {
                            swipeInterstitialShowing = false
                        }
                    }
                }
            } else {
                swipeCountSinceLastInterstitial = nextSwipeCount
            }
        }
        previousSettled = settled
    }

    LaunchedEffect(settled, dramas.size, refreshing) {
        if (dramas.size - settled <= FOR_YOU_FEED_PREFETCH_DISTANCE) {
            onLoadMore()
        }
    }

    var episodesByDrama by remember(appLanguageTag) { mutableStateOf<Map<String, List<Episode>>>(emptyMap()) }
    LaunchedEffect(currentDrama.id, appLanguageTag) {
        if (currentDrama.id !in episodesByDrama) {
            dramaRepo.cachedDetail(currentDrama.id, locale = appLanguageTag)?.second
                ?.takeIf { it.isNotEmpty() }?.let { episodesByDrama = episodesByDrama + (currentDrama.id to it) }
            runCatching { dramaRepo.detail(currentDrama.id, locale = appLanguageTag, forceRefresh = true).second }
                .onSuccess { episodes ->
                    if (episodes.isNotEmpty()) {
                        episodesByDrama = episodesByDrama + (currentDrama.id to episodes)
                    }
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (it is com.kineticafeel.shortdrama.data.net.DramaApiException && it.code == 40402) {
                        onDramaUnavailable(currentDrama.id)
                    }
                }
        }
    }
    val fallbackEpisodes = remember(
        currentDrama.id,
        currentDrama.firstEpisodeUrl,
        currentDrama.firstEpisodeCaptions,
        currentDrama.firstEpisode,
    ) {
        currentDrama.firstEpisode?.let { listOf(it) } ?: currentDrama.firstEpisodeUrl
            ?.takeIf { it.isNotBlank() }
            ?.let {
                listOf(
                    Episode(
                        dramaId = currentDrama.id,
                        index = 1,
                        videoUrl = it,
                        captions = currentDrama.firstEpisodeCaptions,
                    )
                )
            }
            .orEmpty()
    }
    val currentEpisodes = episodesByDrama[currentDrama.id]?.takeIf { it.isNotEmpty() } ?: fallbackEpisodes
    var episodeIndexByDrama by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val requestedEpisodeIndex = episodeIndexByDrama[currentDrama.id] ?: 1
    val currentEpisodeIndex = requestedEpisodeIndex.coerceIn(1, currentEpisodes.size.coerceAtLeast(1))
    LaunchedEffect(currentDrama.id, currentEpisodes.size, requestedEpisodeIndex) {
        if (currentEpisodes.isNotEmpty() && requestedEpisodeIndex != currentEpisodeIndex) {
            episodeIndexByDrama = episodeIndexByDrama + (currentDrama.id to currentEpisodeIndex)
        }
    }
    val currentEpisode = currentEpisodes.getOrNull(currentEpisodeIndex - 1)
        ?: Episode(dramaId = currentDrama.id, index = currentEpisodeIndex, videoUrl = currentDrama.firstEpisodeUrl.orEmpty())
    val currentEpisodeUrl = currentEpisode.videoUrl
    val nextDramaFirstEpisodeUrl = dramas.getOrNull(settled + 1)?.firstEpisodeUrl.orEmpty()

    // 收藏按剧，点赞按集；旧收藏作为本地兜底。
    val stateFlow = remember(currentDrama.id) { repo.observeDrama(currentDrama.id) }
    val stateEntity by stateFlow.collectAsState(initial = null)
    val engagement = rememberDramaEngagement(
        currentDrama, currentEpisode,
        localFavorite = stateEntity?.favorited ?: false,
        legacyLiked = stateEntity?.liked ?: false,
    )
    val favorited = engagement.favorited
    val liked = engagement.liked

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(false) }
    var firstFrameRendered by remember { mutableStateOf(false) }
    var subtitleText by remember { mutableStateOf("") }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    // For u 当前已挂源的剧 id / 集号（切剧或自动切集时用它把上一段进度落库）
    var loadedId by remember { mutableStateOf<String?>(null) }
    var loadedEpisodeIndex by remember { mutableIntStateOf(1) }
    fun isCurrentEpisodeLoaded() = loadedId == currentDrama.id && loadedEpisodeIndex == currentEpisodeIndex
    val latestDramaId by rememberUpdatedState(currentDrama.id)
    val latestEpisodeIndex by rememberUpdatedState(currentEpisodeIndex)
    fun isLatestEpisodeLoaded() = loadedId == latestDramaId && loadedEpisodeIndex == latestEpisodeIndex
    // 上一帧 overlay 是否可见（用于「从播放页返回」这一跳的进度回灌）
    var wasOverlay by remember { mutableStateOf(overlayVisible) }
    var speed by rememberSaveable { mutableStateOf(1.0f) }
    val speedDebugSettings = remember(context) { PlaybackSpeedDebugSettings.get(context) }
    val speedOverride by speedDebugSettings.speedOverride.collectAsState()
    val effectiveSpeed = speedOverride ?: speed
    val qualityState = LocalQualityState.current
    val subtitleEnabledState = LocalSubtitleEnabledState.current
    val subtitleEnabled = subtitleEnabledState.value
    val pipEnabledState = LocalPipEnabledState.current
    val pipEnabled = pipEnabledState.value
    var pendingPipLaunch by remember { mutableStateOf(false) }
    val inPip = rememberIsInPipMode()
    var sheet by remember { mutableStateOf(PlayerSheet.None) }
    var autoAdvanceJob by remember { mutableStateOf<Job?>(null) }
    val reportedPlayStarts = remember { mutableSetOf<String>() }
    // For You 首次开播来源为 for_you；播放结束后自动衔接的下一集来源为 auto_next。
    val playSourceByEpisode = remember { mutableMapOf<String, String>() }

    val residentPlayback = rememberResidentPlaybackBinding(
        exo, currentDrama.id, currentDrama.title, currentEpisodeIndex, currentEpisodes.size.coerceAtLeast(1), playbackAllowed,
        coverUrl = currentDrama.cover,
    )
    val residentLifecycle = LocalLifecycleOwner.current.lifecycle
    val latestPlaybackAllowed by rememberUpdatedState(playbackAllowed)
    fun canStartPlayback() =
        latestPlaybackAllowed && !swipeInterstitialShowing && !watchFullOpening &&
            (residentLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || residentPlayback.background)
    val latestRecommendationIds by rememberUpdatedState(recommendationIds)
    val recordedRecommendations = remember { mutableSetOf<String>() }

    // player → UI
    DisposableEffect(exo, currentDrama.id, currentEpisodeIndex, currentEpisodeUrl, currentEpisodes.size, subtitleEnabled) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                // A prepared frame or a background player is not a displayed recommendation.
                val matchesCurrentVideo = player.currentMediaItem?.localConfiguration?.uri?.toString() == currentEpisodeUrl
                if (player.isPlaying && latestPlaybackAllowed && isCurrentEpisodeLoaded() && matchesCurrentVideo &&
                    residentLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    currentDrama.id in latestRecommendationIds && recordedRecommendations.add(currentDrama.id)
                ) {
                    persistScope.launch {
                        try {
                            dramaRepo.recordForYouRecommendationStarted(currentDrama.id)
                        } catch (error: Exception) {
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            withContext(Dispatchers.Main.immediate) {
                                recordedRecommendations.remove(currentDrama.id)
                            }
                        }
                    }
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing && isCurrentEpisodeLoaded()) {
                    val watchedAt = System.currentTimeMillis()
                    persistScope.launch { repo.recordWatchedAt(currentDrama.id, watchedAt) }
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (!isCurrentEpisodeLoaded()) return
                when (state) {
                    Player.STATE_READY -> durationMs = exo.duration.coerceAtLeast(0L)
                    Player.STATE_ENDED -> {
                        val finishedDrama = currentDramaForStorage
                        val finishedIndex = currentEpisodeIndex
                        val nextIndex = finishedIndex + 1
                        if (nextIndex <= currentEpisodes.size && autoAdvanceJob?.isActive != true) {
                            val dur = exo.duration.coerceAtLeast(0L)
                            autoAdvanceJob = uiScope.launch {
                                repo.savePosition(finishedDrama.id, finishedIndex, dur, dur)
                                if (residentPlayback.background) residentLifecycle.withResumed { }
                                repo.saveLastEpisode(finishedDrama, nextIndex)
                                playSourceByEpisode["${finishedDrama.id}:$nextIndex"] =
                                    ReelPerksAnalytics.PlaySource.AUTO_NEXT
                                episodeIndexByDrama = episodeIndexByDrama + (finishedDrama.id to nextIndex)
                            }
                        }
                    }
                    else -> Unit
                }
            }
            override fun onRenderedFirstFrame() {
                if (!isCurrentEpisodeLoaded()) return
                firstFrameRendered = true
                val startKey = "${currentDrama.id}:$currentEpisodeIndex"
                if (reportedPlayStarts.add(startKey)) {
                    ReelPerksAnalytics.videoPlayStart(
                        dramaId = currentDrama.id,
                        episodeIndex = currentEpisodeIndex,
                        source = playSourceByEpisode[startKey] ?: ReelPerksAnalytics.PlaySource.FOR_YOU,
                        isFirstEpisode = currentEpisodeIndex == 1,
                    )
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (!isCurrentEpisodeLoaded()) return
                ReelPerksAnalytics.videoPlayError(
                    dramaId = currentDrama.id,
                    episodeIndex = currentEpisodeIndex,
                    errorType = error.errorCodeName ?: error.javaClass.simpleName,
                    retryCount = 0,
                )
            }
            override fun onCues(cueGroup: CueGroup) {
                if (isCurrentEpisodeLoaded()) {
                    subtitleText = if (subtitleEnabled) cueGroup.toSubtitleText() else ""
                }
            }
        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }

    // 切剧 / 自动切集 → 切源。双向续播：先存上一段进度，再从 Room 读当前集起播位置。
    LaunchedEffect(
        currentDrama.id,
        currentEpisodeIndex,
        currentEpisodeUrl,
        currentEpisode.captions,
        appLanguageTag,
        subtitleEnabled,
    ) {
        val prevId = loadedId
        val prevEpisodeIndex = loadedEpisodeIndex
        val sameLoadedEpisode = isCurrentEpisodeLoaded()
        val previousPositionMs = exo.currentPosition.coerceAtLeast(0L)
        val previousDurationMs = exo.duration.coerceAtLeast(0L)
        val sameEpisodeProgress = if (sameLoadedEpisode) {
            EpisodePlaybackProgress(
                positionMs = previousPositionMs.coerceAtLeast(positionMs),
                durationMs = previousDurationMs.coerceAtLeast(durationMs),
            )
        } else {
            null
        }
        firstFrameRendered = false
        subtitleText = ""
        positionMs = 0L
        bufferedPositionMs = 0L
        durationMs = 0L
        if (prevId != null && !sameLoadedEpisode) {
            exo.pause()
            repo.savePosition(prevId, prevEpisodeIndex, previousPositionMs, previousDurationMs)
        }
        autoAdvanceJob = null
        if (currentEpisodeUrl.isNotBlank()) {
            val progress = sameEpisodeProgress ?: repo.loadProgress(currentDrama.id, currentEpisodeIndex)
            cacheSession.preparePlayback(currentEpisodeUrl)
            val mediaItem = currentEpisode.toMediaItem(currentDrama.id, appLanguageTag, subtitleEnabled)
            // 读库和预加载交接期间，播放器仍挂着上一集。
            loadedId = currentDrama.id
            loadedEpisodeIndex = currentEpisodeIndex
            positionMs = progress.positionMs
            durationMs = progress.durationMs
            exo.setMediaItem(mediaItem, progress.positionMs)
            exo.playWhenReady = canStartPlayback()
            exo.prepare()
            if (currentEpisodeIndex > 1) {
                repo.saveLastEpisode(currentDramaForStorage, currentEpisodeIndex)
            }
        } else {
            cacheSession.preparePlayback("")
            loadedId = null
            exo.clearMediaItems()
            exo.pause()
        }
    }

    // For You 只预热高频上滑目标：下一部剧首集。当前视频播放产生的缓存会被完整播放器复用，
    // 不额外预热当前剧下一集，避免用户点击 Watch Full 或直接划走时浪费流量。
    VideoPreloadEffect(
        session = cacheSession,
        player = exo,
        targetUrl = nextDramaFirstEpisodeUrl,
        maxBytes = FOR_YOU_NEXT_DRAMA_PRELOAD_BYTES,
        firstFrameRendered = firstFrameRendered,
        enabled = tabVisible && !overlayVisible && !watchFullOpening,
        inPip = inPip,
        adShowing = fullscreenAdShowing || swipeInterstitialShowing,
    )

    EffectivePlayReportEffect(
        exo, currentDrama.id, currentEpisode,
        enabled = playbackAllowed && firstFrameRendered && isCurrentEpisodeLoaded(),
        inPip = inPip,
    )

    val reward = playbackRewards(exo, currentDramaForStorage, currentEpisode,
        enabled = playbackAllowed && isCurrentEpisodeLoaded(),
        inPip = inPip,
        totalEpisodes = maxOf(currentDramaForStorage.episodes, episodesByDrama[currentDrama.id]?.size ?: 0),
    )

    LaunchedEffect(exo, effectiveSpeed) { exo.setPlaybackSpeed(effectiveSpeed) }

    // 进度轮询 + 每 ~5s 落库一次（双向续播的「写」侧）
    LaunchedEffect(currentDrama.id, currentEpisodeIndex) {
        var ticks = 0
        while (true) {
            if (isCurrentEpisodeLoaded()) {
                val pos = exo.currentPosition       // 必须在主线程读
                positionMs = pos
                bufferedPositionMs = exo.bufferedPosition.coerceAtLeast(pos)
                val d = exo.duration
                if (d > 0) durationMs = d
                if (++ticks % 20 == 0 && d > 0) {
                    val id = currentDrama.id
                    val episodeIndex = currentEpisodeIndex
                    persistScope.launch { repo.savePosition(id, episodeIndex, pos, d) }
                }
            }
            delay(250)
        }
    }

    // 被全屏 overlay（如点了 Watch Full 进入播放页）盖住时暂停；移开时从库回灌进度后恢复，
    // 这样在播放页看到的位置能续回 For u（双向续播的「返回」一跳）。
    LaunchedEffect(playbackAllowed, overlayVisible, currentDrama.id, currentEpisodeIndex) {
        if (!playbackAllowed) {
            exo.pause()
        } else if (isCurrentEpisodeLoaded()) {
            if (wasOverlay) {
                val resume = repo.loadPosition(currentDrama.id, currentEpisodeIndex)
                if (isCurrentEpisodeLoaded()) {
                    exo.seekTo(resume)
                    positionMs = resume
                }
            }
            if (isCurrentEpisodeLoaded() && canStartPlayback()) exo.play()
        }
        wasOverlay = overlayVisible
    }

    // 可见 PiP 仅暂停 Activity；小窗关闭或隐藏到 ON_STOP 时必须暂停音视频。
    val lifecycleOwner = LocalLifecycleOwner.current
    val pipEnabledForLifecycle by rememberUpdatedState(pipEnabled)
    fun persistLoadedPosition() {
        val id = loadedId ?: return
        val episodeIndex = loadedEpisodeIndex
        val pos = exo.currentPosition
        val dur = exo.duration.coerceAtLeast(0L)
        persistScope.launch { repo.savePosition(id, episodeIndex, pos, dur) }
    }
    DisposableEffect(lifecycleOwner, exo, activityContext) {
        val activity = activityContext.findActivity()
        val pipLifecycle = PipPlaybackLifecycle(activityContext.isInPip())
        var resumePipOnStart = false
        val pipListener = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { info ->
            pipLifecycle.onModeChanged(info.isInPictureInPictureMode,
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        activity?.addOnPictureInPictureModeChangedListener(pipListener)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    persistLoadedPosition()
                    if (pipLifecycle.shouldPauseOnStop(activityContext.isInPip())) {
                        resumePipOnStart = exo.playWhenReady
                        autoAdvanceJob?.cancel()
                        autoAdvanceJob = null
                        exo.pause()
                        residentPlayback.foreground()
                        activityContext.setPipAutoEnterEnabled(false)
                        return@LifecycleEventObserver
                    }
                    val enteredPip =
                        pipEnabledForLifecycle && exo.isPlaying && activityContext.enterPip(showFailureToast = false)
                    if (!enteredPip && !activityContext.isInPip() &&
                        !residentPlayback.enterBackground(inPip = false)) exo.pause()
                }
                Lifecycle.Event.ON_START -> {
                    // Unlocking can make a paused PiP visible without a fullscreen ON_RESUME.
                    if (resumePipOnStart && isLatestEpisodeLoaded() && canStartPlayback() && activityContext.isInPip()) {
                        exo.play()
                    }
                    resumePipOnStart = false
                }
                Lifecycle.Event.ON_RESUME -> {
                    pipLifecycle.onResume(activityContext.isInPip())
                    val retained = residentPlayback.foreground()
                    if (isLatestEpisodeLoaded() && canStartPlayback() && !retained) exo.play()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            activity?.removeOnPictureInPictureModeChangedListener(pipListener)
            persistLoadedPosition()
        }
    }

    // 离开推荐页时重置 Activity 级 PiP 参数，避免影响后续页面。
    DisposableEffect(activityContext) {
        onDispose {
            activityContext.setPipAutoEnterEnabled(false)
        }
    }

    LaunchedEffect(pipEnabled, isPlaying, playbackAllowed) {
        activityContext.setPipAutoEnterEnabled(
            pipEnabled && isPlaying && playbackAllowed,
        )
    }

    LaunchedEffect(pendingPipLaunch, sheet, pipEnabled, playbackAllowed) {
        if (pendingPipLaunch && pipEnabled && playbackAllowed && sheet == PlayerSheet.None) {
            delay(80)
            activityContext.launchPipFromSwitch(isPlaying = exo.isPlaying && playbackAllowed)
            pendingPipLaunch = false
        }
    }

    // 播放时点一下 → ⏸ 闪现后淡出
    val pauseFlash = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            pauseFlash.snapTo(1f)
            pauseFlash.animateTo(0f, tween(durationMillis = 650))
        } else {
            pauseFlash.snapTo(0f)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { it },
        ) { page ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            ) {
                DramaCover(
                    url = dramas[page].cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
                if (page == pagerState.settledPage && isCurrentEpisodeLoaded()) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                // Keep the whole frame visible. ZOOM crops landscape videos
                                // heavily when they are rendered inside this portrait feed.
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setBackgroundColor(android.graphics.Color.BLACK)
                                applyShortDramaSubtitleStyle()
                                player = exo
                            }
                        },
                        onRelease = { view -> view.player = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .noRippleClickable {
                                if (isCurrentEpisodeLoaded()) {
                                    if (isPlaying) exo.pause() else if (canStartPlayback()) exo.play()
                                }
                            },
                    )
                }
            }
        }

        if (!inPip) {
            // 顶/底压暗遮罩
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(180.dp)
                    .background(Brush.verticalGradient(0f to PlayerScrimBottom, 1f to Color.Transparent)),
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(260.dp)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to PlayerScrimBottom)),
            )

            // 中央播放/暂停
            val centerAlpha = if (!isPlaying) 1f else pauseFlash.value
            if (centerAlpha > 0.01f) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(80.dp)
                        .graphicsLayer { alpha = centerAlpha }
                        .clip(CircleShape)
                        .background(Color(0x33000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(if (!isPlaying) R.drawable.ic_play_arrow else R.drawable.ic_pause),
                        contentDescription = stringResource(if (!isPlaying) R.string.cd_play else R.string.cd_pause),
                        tint = Color.White,
                        modifier = Modifier.size(42.dp),
                    )
                }
            }

            // 右侧操作栏（复用播放页）
            ActionRail(
                favorites = engagement.favorites,
                likes = engagement.likes,
                favorited = favorited,
                liked = liked,
                showCoin = false,
                rewardElapsedMillis = 0L,
                rewardDurationMillis = 0L,
                onToggleFavorite = {
                    val next = !favorited
                    ReelPerksAnalytics.favoriteToggle(
                        dramaId = currentDramaForStorage.id,
                        isFavorited = next,
                        sourcePage = ReelPerksAnalytics.Page.FOR_YOU,
                    )
                    engagement.toggleFavorite()
                },
                onToggleLike = {
                    val next = !liked
                    ReelPerksAnalytics.likeToggle(
                        dramaId = currentDramaForStorage.id,
                        isLiked = next,
                        sourcePage = ReelPerksAnalytics.Page.FOR_YOU,
                    )
                    engagement.toggleLike()
                },
                onMore = { sheet = PlayerSheet.More },
            )

            if (reward.durationMillis > 0L && LocalMoneyEnabled.current && tabVisible && !overlayVisible) {
                DraggableRewardBadge(reward.elapsedMillis, reward.durationMillis, reward.ready) { reward.claim(null, false) }
            }

            // 底部：标题/简介 + Watch Full + 进度条
            // 注意：本页嵌在 Scaffold 内容区，innerPadding 已含底部 Tab 栏（连同导航栏 inset），
            // 故此处不可再加 navigationBarsPadding，否则进度条会被顶高（设计稿里它应紧贴 Tab 栏上沿）。
            //
            // Watch Full 默认隐藏，本剧连续播放满 3 秒后弹出。为避免卡顿，按钮「始终占位」
            // 使列布局完全静止（逐帧零 relayout），动画全部走 graphicsLayer（GPU 层）：
            //   · 标题/简介：隐藏时向下平移盖住按钮空槽，到点后位移归零 → 平滑上移（tween，不回弹）
            //   · 按钮本身：原地缩放 + 淡入，弹簧带回弹（惊喜感），锚点在底部中线像被「顶出来」
            val revealed = isCurrentEpisodeLoaded() && positionMs >= 3_000L
            val titleShift by animateFloatAsState(
                targetValue = if (revealed) 1f else 0f,
                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                label = "watchFullTitleShift",
            )
            val buttonPop by animateFloatAsState(
                targetValue = if (revealed) 1f else 0f,
                // 果冻感：低阻尼=多次来回晃，低刚度=收得慢、会「Q弹」一会儿才停
                animationSpec = spring(
                    dampingRatio = 0.32f,
                    stiffness = Spring.StiffnessLow,
                ),
                label = "watchFullPop",
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                if (subtitleText.isNotBlank()) {
                    PlayerSubtitleOverlay(
                        text = subtitleText,
                        modifier = Modifier
                            .graphicsLayer {
                                translationY = (1f - titleShift) * (42.dp.toPx() + 12.dp.toPx())
                            }
                            .padding(start = 16.dp, end = 74.dp)
                            .fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                // 标题 / 简介 右边界避让右侧操作栏（设计稿标题块宽 285 → 右内距 74dp）
                PlayerTitlePanel(
                    title = currentDrama.title,
                    description = currentDrama.description,
                    onOpenDetail = { navigator.openDramaDetail(currentDrama.id) },
                    modifier = Modifier
                        .graphicsLayer {
                            // 隐藏时下移「按钮高 42 + 间距 12」=54dp 盖住空槽；到点归零上移
                            translationY = (1f - titleShift) * (42.dp.toPx() + 12.dp.toPx())
                        }
                        .padding(start = 16.dp, end = 74.dp),
                )
                Spacer(Modifier.height(12.dp))
                // Watch Full 非全宽（设计稿宽 266，x=17 → 左 16 / 右 93dp）。始终占位，靠 graphicsLayer 显隐。
                WatchFullButton(
                    onClick = {
                        if (!revealed || watchFullOpening || !isCurrentEpisodeLoaded()) return@WatchFullButton
                        val target = currentDramaForStorage
                        ReelPerksAnalytics.contentClick(
                            dramaId = target.id,
                            contentType = ReelPerksAnalytics.ContentType.RECOMMEND,
                            sourcePage = ReelPerksAnalytics.Page.FOR_YOU,
                            position = settled,
                        )
                        // 把 For u 当前集的播放进度先落库，再进播放页，
                        // 这样 PlayerScreen 从 Room 读起播位置时能续上。currentPosition 须主线程读。
                        val pos = exo.currentPosition
                        val dur = exo.duration.coerceAtLeast(0L)
                        val targetEpisodeIndex = currentEpisodeIndex
                        watchFullOpening = true
                        exo.pause()
                        uiScope.launch {
                            repo.saveLastEpisode(target, targetEpisodeIndex)
                            repo.savePosition(target.id, targetEpisodeIndex, pos, dur)
                            navigator.openPlayer(
                                dramaId = target.id,
                                startEpisode = targetEpisodeIndex,
                                source = ReelPerksAnalytics.PlaySource.FOR_YOU,
                            )
                        }
                    },
                    modifier = Modifier
                        .graphicsLayer {
                            // 整体进度（0→1）控制淡入与基础放大
                            val base = buttonPop.coerceIn(0f, 1f)
                            alpha = base
                            // 果冻挤压拉伸：用围绕 1 的过冲量让 X/Y 反向缩放（变宽即变矮），
                            // 弹簧来回振荡 → 按钮像果冻一样左右晃几下才稳。
                            val overshoot = buttonPop - 1f
                            val grow = 0.85f + base * 0.15f
                            scaleX = grow + overshoot * 0.18f
                            scaleY = grow - overshoot * 0.18f
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                        .padding(start = 16.dp, end = 93.dp),
                )
                // 14dp from the button edge to the progress track center.
                Spacer(Modifier.height(2.dp))
                PlayerProgressBar(
                    positionMs = positionMs,
                    bufferedPositionMs = bufferedPositionMs,
                    durationMs = durationMs,
                    isBuffering = isBuffering,
                    episodeKey = currentDrama.id to currentEpisodeIndex,
                    onSeek = if (playbackAllowed && isCurrentEpisodeLoaded() && !inPip &&
                        exo.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) && exo.isCurrentMediaItemSeekable
                    ) ({ target -> exo.seekTo(target); positionMs = target }) else null,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }

    // —— 弹框（复用播放页）——
    when (sheet) {
        PlayerSheet.More -> MoreSheet(
            pipEnabled = pipEnabled,
            onPlaybackSpeed = { sheet = PlayerSheet.Speed },
            onCurrentQuality = { sheet = PlayerSheet.Quality },
            onTogglePip = {
                val next = !pipEnabled
                if (!next || activityContext.ensurePipAvailable()) {
                    pipEnabledState.value = next
                    pendingPipLaunch = next
                    if (next) {
                        sheet = PlayerSheet.None
                    }
                }
            },
            onDismiss = { sheet = PlayerSheet.None },
        )

        PlayerSheet.Quality -> QualitySheet(
            current = qualityState.value,
            onSelect = { qualityState.value = it; sheet = PlayerSheet.None },
            onDismiss = { sheet = PlayerSheet.None },
        )

        PlayerSheet.Speed -> SpeedSheet(
            current = effectiveSpeed,
            onSelect = {
                speed = it
                if (speedOverride != null) speedDebugSettings.setOverride(it)
                sheet = PlayerSheet.None
            },
            onDismiss = { sheet = PlayerSheet.More },
        )

        PlayerSheet.Episodes, PlayerSheet.None -> Unit
    }
}

/** 底部「Watch Full」按钮 → 进入该剧播放页。 */
@Composable
private fun WatchFullButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(SunsetAction)
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Image(painterResource(R.drawable.sunset_play), null, Modifier.size(11.dp, 14.dp))
            Text(
                text = stringResource(R.string.watch_full),
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}
