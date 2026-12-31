package com.kineticafeel.shortdrama.ui.screens.player

import android.content.Context
import android.content.SharedPreferences
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.showEpisodeAdReportingInterstitial
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.config.LocalMoneyEnabled
import com.kineticafeel.shortdrama.config.PlaybackSpeedDebugSettings
import com.kineticafeel.shortdrama.config.PlayerAutoClaimPopupOnlineConfig
import com.kineticafeel.shortdrama.config.PlayerConfigKeys
import com.kineticafeel.shortdrama.config.RemoteConfigCenter
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.data.DramaTextCatalog
import com.kineticafeel.shortdrama.data.Episode
import com.kineticafeel.shortdrama.data.PlaybackRepository
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.dramaLocale
import com.kineticafeel.shortdrama.pushintegration.ResidentAction
import com.kineticafeel.shortdrama.pushintegration.ResidentNotificationRouting
import com.kineticafeel.shortdrama.pushintegration.rememberResidentPlaybackBinding
import com.kineticafeel.shortdrama.pushintegration.residentEpisodeTarget
import com.kineticafeel.shortdrama.ui.components.DramaCover
import com.kineticafeel.shortdrama.ui.components.NativeAdBar
import com.kineticafeel.shortdrama.ui.navigation.LocalFullscreenAdShowing
import com.kineticafeel.shortdrama.ui.pip.LocalPipEnabledState
import com.kineticafeel.shortdrama.ui.pip.PipPlaybackLifecycle
import com.kineticafeel.shortdrama.ui.pip.ensurePipAvailable
import com.kineticafeel.shortdrama.ui.pip.enterPip
import com.kineticafeel.shortdrama.ui.pip.findActivity
import com.kineticafeel.shortdrama.ui.pip.isInPip
import com.kineticafeel.shortdrama.ui.pip.launchPipFromSwitch
import com.kineticafeel.shortdrama.ui.pip.rememberIsInPipMode
import com.kineticafeel.shortdrama.ui.pip.setPipAutoEnterEnabled
import com.kineticafeel.shortdrama.ui.theme.PlayerProgress
import com.kineticafeel.shortdrama.ui.theme.PlayerScrimBottom
import java.io.EOFException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger

/** 当前打开的底部弹框。 */
enum class PlayerSheet { None, Episodes, More, Quality, Speed }

/** 可选播放速度（含默认 1.0）。 */
val SpeedOptions = listOf(2.0f, 1.5f, 1.25f, 1.0f, 0.75f, 0.5f)

private const val MaxPlaybackNetworkRetries = 3
private const val PlaybackRetryBaseDelayMillis = 700L
private const val PlayerChromeAutoHideDelayMillis = 3_000L
private const val PlayerChromeFadeMillis = 220
/** 播放器底部原生广告自动刷新间隔。 */
private const val PlayerNativeAdRefreshIntervalMillis = 30_000L
private const val RewardCashTossDurationMillis = 1_150
private const val RewardCashTossLoopPauseMillis = 900L
/** Scrim layer height. */
private val PlayerBottomScrimHeight = 92.dp
private val RailActionGap = 14.dp
private val RailIconLabelGap = 4.dp
/** Backing circles. */
private val RailIconSize = 32.dp
private val RewardFlashGold = Color(0xFFFFD54A) // 发奖飘字 "+$X" 金色（暗底高对比，保留备用）

// 「可领取」一叠钱抛物线动效参数：自然的「上抛 → 顶点 → 回落」抛物线，多叠错峰抛出形成喷泉感。

// 每个被抛出的现金叠：错开起飞时间（delay）+ 各异的顶点高度 / 横向漂移 / 翻转 / 大小，
// 让多叠钱像喷泉一样先后跃出、互不重叠，自然而不机械。delay 以「单叠时长」为单位（0=最先抛）。
private val RewardCashTossSpecs = listOf(
    RewardCashTossSpec(delay = 0.00f, peakHeight = 34.dp, driftX = (-7).dp, spin = -20f, size = 40.dp),
    RewardCashTossSpec(delay = 0.22f, peakHeight = 30.dp, driftX = 8.dp, spin = 22f, size = 36.dp),
    RewardCashTossSpec(delay = 0.44f, peakHeight = 26.dp, driftX = (-3).dp, spin = -12f, size = 32.dp),
)

private data class RewardCashTossSpec(
    val delay: Float,       // 起飞延迟（占整轮时长比例）
    val peakHeight: Dp,     // 抛物线顶点相对中心的上升高度
    val driftX: Dp,         // 横向漂移
    val spin: Float,        // 全程翻转角度
    val size: Dp,           // 该叠尺寸（远近层次）
)

/**
 * 播放详情页（复刻设计稿 1244-568 / 646）。
 *
 * - 分页承载剧集：[VerticalPager]，禁止用户滑动切集；自动连播 / 剧集面板仍可程序化切页。
 * - 门控：可点到的最远集 = maxUnlockedIndex；当前集播完后才开放下一集，无法跨级。
 * - 点击画面切换播放/暂停（暂停常驻 ▶，播放时点一下闪现 ⏸）。
 * - 右侧 ★收藏 / ♥单集点赞 写入 Room 并上报 V2，点按回弹 + 变色；进度条金钱越过即跳起淡出。
 * - 缓存（Room）：进入恢复「上次看的集 + 该集进度」；切集 / 退出 / 进后台时保存。
 */
@Composable
fun PlayerScreen(
    dramaId: String,
    onBack: () -> Unit,
    startEpisode: Int? = null,
    source: String = ReelPerksAnalytics.PlaySource.CARD,
) {
    val context = LocalContext.current
    val contentLocale = LocalAppLanguage.current.dramaLocale()
    val dramaRepo = remember(context) { DramaRepository.get(context) }
    var content by remember(dramaId) { mutableStateOf<Pair<Drama, List<Episode>>?>(null) }
    var loadFailed by remember(dramaId) { mutableStateOf(false) }
    LaunchedEffect(dramaId, contentLocale) {
        loadFailed = false
        dramaRepo.cachedDetail(dramaId, locale = contentLocale)?.let { content = it }
        runCatching { dramaRepo.detail(dramaId, locale = contentLocale, forceRefresh = true) }
            .onSuccess { content = it }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                if (it is com.kineticafeel.shortdrama.data.net.DramaApiException && it.code == 40402) content = null
                loadFailed = true
            }
    }
    val loaded = content
    if (loaded == null || loaded.second.isEmpty()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            when {
                loaded != null -> Text(text = stringResource(R.string.list_empty), color = Color.White, fontSize = 14.sp)
                !loadFailed -> CircularProgressIndicator(color = Color.White)
                else -> Text(text = stringResource(R.string.drama_load_failed), color = Color.White, fontSize = 14.sp)
            }
        }
        return
    }
    PlayerContent(
        drama = loaded.first,
        episodes = loaded.second,
        startEpisode = startEpisode,
        source = source,
        onBack = onBack,
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerContent(
    drama: Drama,
    episodes: List<Episode>,
    startEpisode: Int?,
    source: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activityContext = LocalView.current.context
    // 切集广告（INT_EPISODE）需要 FragmentActivity；解析不到则跳过广告、切集照常。
    val episodeAdActivity = remember(context) { context.findActivity() as? FragmentActivity }
    val playerActivity = remember(activityContext) { activityContext.findActivity() }
    val appLanguageTag = LocalAppLanguage.current.tag
    val displayDrama = remember(context, appLanguageTag, drama) {
        DramaTextCatalog.get(context).localize(drama, appLanguageTag)
    }
    val moneyEnabled = LocalMoneyEnabled.current
    val navigator = com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator.current
    val dramaId = drama.id
    TrackReelPerksPage(ReelPerksAnalytics.Page.PLAYER, source = source)
    val episodeCount = episodes.size
    val repo = remember { PlaybackRepository.create(context) }
    // 保存类协程需在页面销毁后仍能完成（退出时存进度），故用独立 scope，不随组合取消。
    val persistScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    val uiScope = rememberCoroutineScope()
    var keepScreenOn by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        RemoteConfigCenter.awaitReady()
        keepScreenOn = RemoteConfigCenter.getBoolean(PlayerConfigKeys.KEEP_SCREEN_ON)
    }

    DisposableEffect(playerActivity, keepScreenOn) {
        val window = playerActivity?.window
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (keepScreenOn) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    val cacheSession = remember { VideoPreloadCache.session(context, VideoPreloadOwner.PLAYER) }
    val mediaSourceFactory = remember { cacheSession.mediaSourceFactory() }
    val exo = remember {
        ExoPlayer.Builder(context, mediaSourceFactory).build().apply {
            addListener(cacheSession.listener)
            // Media3 manages CPU/Wi-Fi locks while playing/buffering and releases them on pause/error/release.
            setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = true
        }
    }
    val playerReleased = remember { AtomicBoolean(false) }
    DisposableEffect(Unit) {
        playerReleased.set(false)
        onDispose {
            if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: release drama=$dramaId") }
            playerReleased.set(true)
            exo.release()
            cacheSession.release()
        }
    }

    // 首次同步读出初始进度，避免 Pager 起始页闪跳
    var initial by remember(dramaId) { mutableStateOf<com.kineticafeel.shortdrama.data.DramaState?>(null) }
    LaunchedEffect(dramaId) { initial = repo.loadDrama(dramaId) }
    val init = initial
    if (init == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }

    // 响应式状态（收藏 / 点赞 / 解锁集数），回退到初始值
    val stateEntity by repo.observeDrama(dramaId).collectAsState(initial = null)
    var localMaxUnlocked by remember(dramaId) { mutableIntStateOf(init.maxUnlockedIndex) }
    val maxUnlocked = maxOf(stateEntity?.maxUnlockedIndex ?: init.maxUnlockedIndex, localMaxUnlocked)

    val pageCount = minOf(maxUnlocked + 1, episodeCount).coerceAtLeast(1)
    // 起始集：详情页点某集 → 用 startEpisode；否则用缓存的上次观看集
    val startIndex = (startEpisode ?: init.lastEpisodeIndex).coerceIn(1, episodeCount)
    val pagerState = rememberPagerState(
        initialPage = (startIndex - 1).coerceIn(0, pageCount - 1),
    ) { pageCount }

    val currentIndex = (pagerState.settledPage + 1).coerceIn(1, episodeCount)
    val currentEpisode = episodes[currentIndex - 1]
    val episodeProgress = stringResource(R.string.player_episode_progress, currentIndex, displayDrama.episodes)
    val engagement = rememberDramaEngagement(
        drama, currentEpisode,
        localFavorite = stateEntity?.favorited ?: init.favorited,
        legacyLiked = stateEntity?.liked ?: init.liked,
    )
    val favorited = engagement.favorited
    val liked = engagement.liked

    var isPlaying by remember { mutableStateOf(exo.isPlaying) }
    var isBuffering by remember { mutableStateOf(false) }
    var firstFrameRendered by remember { mutableStateOf(false) }
    var subtitleText by remember { mutableStateOf("") }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var speed by rememberSaveable(dramaId) { mutableStateOf(1.0f) }
    val speedDebugSettings = remember(context) { PlaybackSpeedDebugSettings.get(context) }
    val speedOverride by speedDebugSettings.speedOverride.collectAsState()
    val effectiveSpeed = speedOverride ?: speed
    val qualityState = LocalQualityState.current
    val subtitleEnabledState = LocalSubtitleEnabledState.current
    val subtitleEnabled = subtitleEnabledState.value
    val pipEnabledState = LocalPipEnabledState.current
    val pipEnabled = pipEnabledState.value
    val fullscreenAdShowing = LocalFullscreenAdShowing.current
    var pendingPipLaunch by remember { mutableStateOf(false) }
    val inPip = rememberIsInPipMode()
    var sheet by remember { mutableStateOf(PlayerSheet.None) }
    var autoAdvanceJob by remember { mutableStateOf<Job?>(null) }
    var playbackRetryJob by remember { mutableStateOf<Job?>(null) }
    var playbackRetryAttempt by remember { mutableIntStateOf(0) }
    var loadedIndex by remember(dramaId) { mutableIntStateOf(startIndex) }
    // Keep the identity of the media actually loaded. A refreshed list can shrink or reorder
    // before the media-switch effect runs; indexing that list with loadedIndex is unsafe.
    var loadedEpisode by remember(dramaId) { mutableStateOf<Episode?>(null) }
    var hasLoadedMedia by remember(dramaId) { mutableStateOf(false) }
    var pendingSwitchMethod by remember { mutableStateOf<String?>(null) }
    var preparedSwitchMethod by remember(dramaId, currentIndex) { mutableStateOf<String?>(null) }
    val reportedPlayStarts = remember(dramaId) { mutableSetOf<String>() }
    // 首次开播沿用进入播放器时的来源；自动联播产生的新一集单独标记为 auto_next。
    val playSourceByEpisode = remember(dramaId) { mutableMapOf<String, String>() }
    // 右上角提现进度提醒浮窗的数据源（最近可及特殊档 / 全部提现完），进入播放器即开始收集。
    val withdrawHintController = rememberPlayerWithdrawHintController()
    // 自动奖励弹框：默认 noPopup，Application 读取 Remote Config 后更新内存缓存。
    // 播放器只收集缓存 Flow，不在进页时再读取远端或打印配置日志；不限制地区。
    val autoClaimPopupController = remember { PlayerAutoClaimPopupController() }
    val autoClaimPopupConfig by PlayerAutoClaimPopupOnlineConfig.config.collectAsState()
    var autoPopupRewardAmount by remember { mutableStateOf<Long?>(null) }
    autoClaimPopupController.enabled = moneyEnabled
    LaunchedEffect(autoClaimPopupConfig) {
        autoClaimPopupController.updateConfig(autoClaimPopupConfig)
    }

    val playbackLifecycle = LocalLifecycleOwner.current.lifecycle
    var playbackResumed by remember { mutableStateOf(playbackLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(playbackLifecycle) {
        val observer = LifecycleEventObserver { _, _ -> playbackResumed = playbackLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        playbackLifecycle.addObserver(observer)
        onDispose { playbackLifecycle.removeObserver(observer) }
    }
    loadedEpisode?.let { episode ->
        EffectivePlayReportEffect(
            exo, dramaId, episode,
            enabled = hasLoadedMedia && loadedIndex == currentIndex && firstFrameRendered && !fullscreenAdShowing,
            inPip = inPip,
        )
    }
    val reward = playbackRewards(exo, displayDrama, loadedEpisode,
        enabled = hasLoadedMedia && loadedIndex == currentIndex && !fullscreenAdShowing && playbackResumed,
        inPip = inPip,
        totalEpisodes = maxOf(displayDrama.episodes, episodeCount),
        onContentCompleted = autoClaimPopupController::onEpisodeCompleted,
        onRingCommitted = {
            autoPopupRewardAmount = null
            autoClaimPopupController.onClaimCompleted()
        })
    val rewardReady = reward.ready
    val latestWatchReward by rememberUpdatedState(reward)
    var episodeInterstitialRound by remember { mutableStateOf<Long?>(null) }
    var episodeTransitionAd by remember { mutableStateOf(false) }
    fun claimRing(amount: Long?, resumeAfter: Boolean) {
        if (episodeTransitionAd) return
        val useEpisodeAd = reward.ready && episodeInterstitialRound == reward.round
        if (useEpisodeAd) episodeInterstitialRound = null
        reward.claim(amount, resumeAfter, useEpisodeAd)
    }
    val rewardRoundKey = reward.round.toInt()
    PlayerWatchProgressToasts(
        controller = withdrawHintController,
        enabled = moneyEnabled && playbackResumed && !inPip && !fullscreenAdShowing,
    )

    // 环形进度首次到达满格时处理当前配置：noPopup 上报 close，模式 2/3 判断是否弹框。
    // 同 roundKey 由控制器防重。
    LaunchedEffect(
        rewardReady,
        rewardRoundKey,
        autoClaimPopupController.config,
        autoClaimPopupController.enabled,
    ) {
        if (rewardReady) {
            autoClaimPopupController.onRingCompleted(roundKey = rewardRoundKey) {
                ReelPerksAnalytics.rewardPopupShow(
                    popTriggerMode = ReelPerksAnalytics.RewardPopupTriggerMode.CLOSE,
                    cycleUnclaimNum = null,
                    cycleConfigN = null,
                )
            }
        }
    }

    // 弹框触发时只预抽本轮金额、不入账；领取时再发放同一个值，保证展示与到账一致。
    val autoPopupTrigger = autoClaimPopupController.pendingTrigger
    LaunchedEffect(autoPopupTrigger, playbackResumed, reward.coins) {
        if (!playbackResumed) return@LaunchedEffect
        if (autoPopupTrigger == null) {
            autoPopupRewardAmount = null
            return@LaunchedEffect
        }
        if (autoPopupRewardAmount == null) autoPopupRewardAmount = reward.coins
    }

    val onClaimReward: () -> Unit = { claimRing(null, false) }

    val residentPlayback = rememberResidentPlaybackBinding(
        exo, dramaId, displayDrama.title, loadedIndex, pageCount, !fullscreenAdShowing,
        coverUrl = displayDrama.cover, totalEpisodes = episodeCount,
    )
    val residentRequest by ResidentNotificationRouting.request.collectAsState()
    val residentLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(residentRequest, hasLoadedMedia) {
        val request = residentRequest ?: return@LaunchedEffect
        if (request.dramaId != dramaId || !hasLoadedMedia) return@LaunchedEffect
        residentLifecycle.withResumed { }
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: notification action=${request.action} cancelAuto=${autoAdvanceJob?.isActive}") }
        autoAdvanceJob?.cancel()
        val offset = when (request.action) {
            ResidentAction.PREVIOUS -> -1
            ResidentAction.NEXT -> 1
            else -> 0
        }
        ResidentNotificationRouting.consume(request)
        if (offset != 0) {
            pendingSwitchMethod = ReelPerksAnalytics.SwitchMethod.SWIPE
            pagerState.scrollToPage(residentEpisodeTarget(request, pageCount) - 1)
        }
    }

    // player → UI
    DisposableEffect(exo, loadedIndex, pageCount, episodeCount, appLanguageTag, subtitleEnabled) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: playing episode=$loadedIndex value=$playing") }
                if (playing) {
                    val watchedAt = System.currentTimeMillis()
                    persistScope.launch { repo.recordWatchedAt(dramaId, watchedAt) }
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (BuildConfig.SHOW_LOG) {
                    val name = when (state) {
                        Player.STATE_IDLE -> "IDLE"
                        Player.STATE_BUFFERING -> "BUFFERING"
                        Player.STATE_READY -> "READY"
                        Player.STATE_ENDED -> "ENDED"
                        else -> state.toString()
                    }
                    CoreLogger.d("EpisodeSwitch: player_state episode=$loadedIndex state=$name media=${exo.currentMediaItem?.mediaId} playWhenReady=${exo.playWhenReady}")
                }
                when (state) {
                    Player.STATE_READY -> {
                        playbackRetryAttempt = 0
                        playbackRetryJob?.cancel()
                        playbackRetryJob = null
                        durationMs = exo.duration.coerceAtLeast(0L)
                    }
                    Player.STATE_ENDED -> {
                        val finishedIndex = loadedIndex
                        if (finishedIndex < episodeCount) {
                            localMaxUnlocked = maxOf(localMaxUnlocked, finishedIndex + 1)
                        }
                        val nextPage = finishedIndex
                        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: auto_check episode=$finishedIndex pages=$pageCount total=$episodeCount active=${autoAdvanceJob?.isActive == true}") }
                        if (finishedIndex < episodeCount && nextPage < pageCount && autoAdvanceJob?.isActive != true) {
                            autoAdvanceJob = uiScope.launch {
                                val dur = exo.duration.coerceAtLeast(0L)
                                if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: save_end episode=$finishedIndex durationMs=$dur") }
                                repo.savePosition(dramaId, finishedIndex, dur, dur)
                                if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: end_saved episode=$finishedIndex background=${residentPlayback.background}") }
                                // Completing a background episode must not display a cut-episode ad in background.
                                if (residentPlayback.background) residentLifecycle.withResumed { }
                                if (ResidentNotificationRouting.request.value?.dramaId == dramaId) return@launch
                                pendingSwitchMethod = ReelPerksAnalytics.SwitchMethod.AUTO_NEXT
                                if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: auto_scroll from=$finishedIndex to=${nextPage + 1}") }
                                pagerState.animateScrollToPage(nextPage)
                                if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: scroll_done target=${nextPage + 1} settled=${pagerState.settledPage + 1}") }
                            }
                        }
                    }
                    else -> Unit
                }
            }
            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
                if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: first_frame episode=$loadedIndex") }
                val startKey = "$dramaId:$loadedIndex"
                if (reportedPlayStarts.add(startKey)) {
                    ReelPerksAnalytics.videoPlayStart(
                        dramaId = dramaId,
                        episodeIndex = loadedIndex,
                        source = playSourceByEpisode[startKey] ?: source,
                        isFirstEpisode = loadedIndex == 1,
                    )
                }
            }
            override fun onCues(cueGroup: CueGroup) {
                subtitleText = if (subtitleEnabled) cueGroup.toSubtitleText() else ""
            }
            override fun onPlayerError(error: PlaybackException) {
                val retryAttempt = playbackRetryAttempt + 1
                if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: player_error episode=$loadedIndex code=${error.errorCodeName}") }
                ReelPerksAnalytics.videoPlayError(
                    dramaId = dramaId,
                    episodeIndex = loadedIndex,
                    errorType = error.errorCodeName ?: error.javaClass.simpleName,
                    retryCount = retryAttempt,
                )
                if (!error.isRecoverableNetworkSourceError()) return
                if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: retry_check episode=$loadedIndex attempt=$retryAttempt max=$MaxPlaybackNetworkRetries active=${playbackRetryJob?.isActive == true}") }
                if (playbackRetryJob?.isActive == true) return
                if (retryAttempt > MaxPlaybackNetworkRetries) return
                val retryIndex = loadedIndex
                val retryEpisode = episodes.getOrNull(retryIndex - 1)
                    ?.takeIf { it.videoUrl.isNotBlank() }
                    ?: return
                val retryPosition = exo.currentPosition.coerceAtLeast(positionMs).coerceAtLeast(0L)
                playbackRetryAttempt = retryAttempt
                playbackRetryJob = uiScope.launch {
                    if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: retry_scheduled episode=$retryIndex attempt=$retryAttempt") }
                    delay(PlaybackRetryBaseDelayMillis * retryAttempt)
                    if (loadedIndex != retryIndex) return@launch
                    if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: retry_start episode=$retryIndex attempt=$retryAttempt startMs=$retryPosition") }
                    cacheSession.preparePlayback(retryEpisode.videoUrl)
                    exo.setMediaItem(retryEpisode.toMediaItem(dramaId, appLanguageTag, subtitleEnabled), retryPosition)
                    exo.prepare()
                    exo.play()
                    if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: retry_play_called episode=$retryIndex attempt=$retryAttempt") }
                    playbackRetryJob = null
                }
            }
        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }

    // 同一次切集只请求一次广告。字幕、语言和片源更新只重启下面的媒体加载。
    val waitingForEpisodeAd = hasLoadedMedia && currentIndex != loadedIndex && preparedSwitchMethod == null
    LaunchedEffect(dramaId, currentIndex) {
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: page drama=$dramaId page=$currentIndex loaded=$loadedIndex waitAd=$waitingForEpisodeAd method=$pendingSwitchMethod") }
        if (!waitingForEpisodeAd) return@LaunchedEffect
        val previousIndex = loadedIndex
        val switchMethod = pendingSwitchMethod ?: ReelPerksAnalytics.SwitchMethod.SWIPE
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: page_settled from=$previousIndex to=$currentIndex") }
        repo.savePosition(dramaId, previousIndex, exo.currentPosition, exo.duration.coerceAtLeast(0L))
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: previous_saved episode=$previousIndex background=${residentPlayback.background}") }
        exo.pause()
        if (residentPlayback.background) residentLifecycle.withResumed { }
        val readyRound = latestWatchReward.takeIf { it.ready }?.round
        episodeTransitionAd = true
        val display = try {
            if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: ad_begin episode=$currentIndex") }
            showEpisodeAdReportingInterstitial(episodeAdActivity, readyRound?.let { "ring:$it" })
        } finally {
            episodeTransitionAd = false
            if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: ad_exit episode=$currentIndex cancelled=${coroutineContext[Job]?.isCancelled}") }
        }
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: ad_return episode=$currentIndex") }
        if (BuildConfig.SHOW_LOG) {
            val outcome = when (val result = display.result) {
                null -> "no_result"
                is com.kineticafeel.shortdrama.ad.AdResult.Failure -> "failed reason=${result.error.reason}"
                else -> "closed"
            }
            CoreLogger.d("EpisodeSwitch: ad_result episode=$currentIndex result=$outcome")
        }
        if (readyRound != null && display.interstitialShown) {
            // 已满圆环可以归属本次集间插屏，消费后不能再用于其它奖励。
            episodeInterstitialRound = readyRound
        }
        preparedSwitchMethod = switchMethod
        pendingSwitchMethod = null
    }

    LaunchedEffect(dramaId, currentIndex, waitingForEpisodeAd, appLanguageTag, subtitleEnabled,
        currentEpisode.videoUrl, currentEpisode.captions) {
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: media_effect episode=$currentIndex loaded=$loadedIndex waitAd=$waitingForEpisodeAd") }
        if (waitingForEpisodeAd) return@LaunchedEffect
        val previousIndex = loadedIndex
        val sameLoadedEpisode = hasLoadedMedia && currentIndex == previousIndex
        playbackRetryJob?.cancel()
        playbackRetryJob = null
        playbackRetryAttempt = 0
        firstFrameRendered = false
        subtitleText = ""
        positionMs = 0L
        bufferedPositionMs = 0L
        durationMs = 0L
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: progress_begin episode=$currentIndex sameEpisode=$sameLoadedEpisode") }
        val cachedProgress = if (sameLoadedEpisode) null else repo.loadProgress(dramaId, currentIndex)
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: progress_done episode=$currentIndex cachedMs=${cachedProgress?.positionMs}") }
        val startPos = cachedProgress?.positionMs
            ?: exo.currentPosition.coerceAtLeast(0L)
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: preload_handoff episode=$currentIndex") }
        cacheSession.preparePlayback(currentEpisode.videoUrl)
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: preload_done episode=$currentIndex") }
        val mediaItem = currentEpisode.toMediaItem(dramaId, appLanguageTag, subtitleEnabled)
        // 查进度或等待预加载时 ExoPlayer 仍持有旧片源。换源前才更新已加载集号，防止下一集复用旧集片尾。
        loadedIndex = currentIndex
        loadedEpisode = currentEpisode
        positionMs = startPos
        durationMs = cachedProgress?.durationMs
            ?: exo.duration.coerceAtLeast(0L)
        if (BuildConfig.SHOW_LOG) {
            CoreLogger.d(
                "Player: load drama=$dramaId from=$previousIndex episode=$currentIndex " +
                    "sameEpisode=$sameLoadedEpisode startMs=$startPos storedDurationMs=${cachedProgress?.durationMs}",
            )
        }
        preparedSwitchMethod?.let { method ->
            ReelPerksAnalytics.episodeSwitch(
                dramaId = dramaId,
                fromEpisode = previousIndex,
                toEpisode = currentIndex,
                switchMethod = method,
            )
            playSourceByEpisode["$dramaId:$currentIndex"] =
                if (method == ReelPerksAnalytics.SwitchMethod.AUTO_NEXT) {
                    ReelPerksAnalytics.PlaySource.AUTO_NEXT
                } else {
                    source
                }
            preparedSwitchMethod = null
        }
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: set_media episode=$currentIndex startMs=$startPos") }
        exo.setMediaItem(mediaItem, startPos)
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: prepare media=${mediaItem.mediaId}") }
        exo.prepare()
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: play_request episode=$currentIndex") }
        exo.play()
        hasLoadedMedia = true
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: history_save drama=$dramaId episode=$currentIndex") }
        repo.saveLastEpisode(drama, currentIndex)
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: history_saved drama=$dramaId episode=$currentIndex") }
    }

    VideoPreloadEffect(
        session = cacheSession,
        player = exo,
        targetUrl = if (loadedIndex < pageCount) episodes.getOrNull(loadedIndex)?.videoUrl.orEmpty() else "",
        maxBytes = 4L * 1024 * 1024,
        firstFrameRendered = firstFrameRendered,
        inPip = inPip,
        adShowing = fullscreenAdShowing,
    )

    LaunchedEffect(exo, effectiveSpeed) { exo.setPlaybackSpeed(effectiveSpeed) }

    // 轮询进度 + 每 ~5s 落库一次
    LaunchedEffect(pagerState.settledPage) {
        var ticks = 0
        while (true) {
            val pos = exo.currentPosition        // 必须在主线程读 ExoPlayer
            positionMs = pos
            bufferedPositionMs = exo.bufferedPosition.coerceAtLeast(pos)
            val d = exo.duration
            if (d > 0) durationMs = d
            if (++ticks % 20 == 0 && d > 0) {
                // 位置、时长和集号在同一时刻读出，异步落库时播放器可能已切集。
                val playingIndex = loadedIndex
                persistScope.launch {
                    repo.savePosition(dramaId, playingIndex, pos, d)
                }
            }
            delay(250)
        }
    }

    // 可见 PiP 只触发 ON_PAUSE；已有小窗触发 ON_STOP 时也必须暂停。回前台时按原播放意图续播。
    val lifecycleOwner = LocalLifecycleOwner.current
    val pipEnabledForLifecycle by rememberUpdatedState(pipEnabled)
    val fullscreenAdShowingForLifecycle by rememberUpdatedState(fullscreenAdShowing)
    // 记住「进后台前是否在播放」：用于回前台自动续播（插页广告 / 回桌面再回来等）。
    // 用户手动暂停后进后台则保持 false，回来不强行续播。
    var resumeOnForeground by remember { mutableStateOf(false) }
    var resumeAfterFullscreenAd by remember { mutableStateOf(false) }

    LaunchedEffect(fullscreenAdShowing) {
        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: fullscreen showing=$fullscreenAdShowing loaded=$loadedIndex switchingAd=$episodeTransitionAd") }
        if (fullscreenAdShowing) {
            resumeAfterFullscreenAd = exo.isPlaying
            exo.pause()
        } else {
            val shouldResume = resumeAfterFullscreenAd || resumeOnForeground
            resumeAfterFullscreenAd = false
            resumeOnForeground = false
            if (shouldResume && !playerReleased.get() && !activityContext.isInPip()) {
                exo.play()
            }
        }
    }

    DisposableEffect(lifecycleOwner, exo, activityContext) {
        val activity = activityContext.findActivity()
        val pipLifecycle = PipPlaybackLifecycle(activityContext.isInPip())
        val pipListener = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { info ->
            pipLifecycle.onModeChanged(
                info.isInPictureInPictureMode,
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            )
        }
        activity?.addOnPictureInPictureModeChangedListener(pipListener)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> pipLifecycle.onResume(activityContext.isInPip())
                Lifecycle.Event.ON_STOP -> {
                    val pos = exo.currentPosition
                    val dur = exo.duration.coerceAtLeast(0L)
                    val playingIndex = loadedIndex
                    if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: stop page=${pagerState.settledPage + 1} loaded=$playingIndex posMs=$pos durationMs=$dur switchingAd=$episodeTransitionAd") }
                    persistScope.launch { repo.savePosition(dramaId, playingIndex, pos, dur) }
                    if (pipLifecycle.shouldPauseOnStop(activityContext.isInPip())) {
                        // Closing PiP can deliver ON_STOP before mode=false. It is no longer visible;
                        // do not treat enterPip()'s already-in-PiP result as permission to keep playing.
                        resumeOnForeground = exo.playWhenReady
                        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: pip_stop cancelAuto=${autoAdvanceJob?.isActive} cancelRetry=${playbackRetryJob?.isActive}") }
                        autoAdvanceJob?.cancel()
                        playbackRetryJob?.cancel()
                        playbackRetryJob = null
                        exo.pause()
                        residentPlayback.foreground()
                        activityContext.setPipAutoEnterEnabled(false)
                        return@LifecycleEventObserver
                    }
                    val enteredPip =
                        pipEnabledForLifecycle && exo.isPlaying && activityContext.enterPip(showFailureToast = false)
                    if (!enteredPip && !activityContext.isInPip()) {
                        val retained = residentPlayback.enterBackground(inPip = false)
                        resumeOnForeground = !retained && exo.isPlaying
                        if (!retained) exo.pause()
                    } else {
                        // PiP 路径：本就继续播放，回来无需续播。
                        resumeOnForeground = false
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: start page=${pagerState.settledPage + 1} loaded=$loadedIndex resume=$resumeOnForeground ad=$fullscreenAdShowingForLifecycle firstFrame=$firstFrameRendered") }
                    residentPlayback.foreground()
                    // Activity 再次可见（包括锁屏后恢复小窗）时，仅恢复此前被自动暂停的播放。
                    if (resumeOnForeground && !fullscreenAdShowingForLifecycle) {
                        resumeOnForeground = false
                        exo.play()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            activity?.removeOnPictureInPictureModeChangedListener(pipListener)
            val pos = exo.currentPosition
            val dur = exo.duration.coerceAtLeast(0L)
            val playingIndex = loadedIndex
            persistScope.launch { repo.savePosition(dramaId, playingIndex, pos, dur) }
        }
    }

    // 离开播放页时重置 Activity 级 PiP 参数，避免影响后续页面。
    DisposableEffect(activityContext) {
        onDispose {
            activityContext.setPipAutoEnterEnabled(false)
        }
    }

    LaunchedEffect(pipEnabled, isPlaying) {
        activityContext.setPipAutoEnterEnabled(pipEnabled && isPlaying)
    }

    LaunchedEffect(pendingPipLaunch, sheet, pipEnabled) {
        if (pendingPipLaunch && pipEnabled && sheet == PlayerSheet.None) {
            delay(80)
            activityContext.launchPipFromSwitch(isPlaying = exo.isPlaying)
            pendingPipLaunch = false
        }
    }

    // 播放时点一下 → ⏸ 闪现后淡出（暂停态由常驻 ▶ 表示）
    val pauseFlash = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            pauseFlash.snapTo(1f)
            pauseFlash.animateTo(0f, tween(durationMillis = 650))
        } else {
            pauseFlash.snapTo(0f)
        }
    }

    var chromeVisible by remember { mutableStateOf(true) }
    var chromeInteractionKey by remember { mutableIntStateOf(0) }
    var suppressNextPlaybackToggle by remember { mutableStateOf(false) }
    fun revealChrome() {
        chromeVisible = true
        chromeInteractionKey++
    }
    val chromeVisibleForPointer by rememberUpdatedState(chromeVisible)
    val sheetForPointer by rememberUpdatedState(sheet)
    val inPipForPointer by rememberUpdatedState(inPip)
    LaunchedEffect(inPip, sheet, chromeInteractionKey, isPlaying) {
        if (inPip || sheet != PlayerSheet.None) return@LaunchedEffect
        chromeVisible = true
        // 暂停时保留当前集数和操作入口，恢复播放后再开始计时。
        if (!isPlaying) return@LaunchedEffect
        delay(PlayerChromeAutoHideDelayMillis)
        chromeVisible = false
    }
    val chromeAlpha by animateFloatAsState(
        targetValue = if (chromeVisible) 1f else 0f,
        animationSpec = tween(durationMillis = PlayerChromeFadeMillis),
        label = "playerChromeAlpha",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.changedToDownIgnoreConsumed() }) {
                            suppressNextPlaybackToggle =
                                !chromeVisibleForPointer && !inPipForPointer && sheetForPointer == PlayerSheet.None
                            revealChrome()
                        }
                    }
                }
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            // —— 视频区：程序化切集；下边界落在剧集面板之上（对齐设计稿 Cover 高度 725）——
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = false,
                    key = { it },
                ) { page ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                    ) {
                        // 封面占位（视频就绪前 / 非停靠页）
                        DramaCover(
                            url = displayDrama.cover,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )
                        // 只有停靠页挂真实视频 + 点击切换播放/暂停
                        if (page == pagerState.settledPage) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        // Preserve the source aspect ratio so landscape videos
                                        // are letterboxed instead of enlarged and cropped.
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        setKeepContentOnPlayerReset(false)
                                        setBackgroundColor(android.graphics.Color.BLACK)
                                        applyShortDramaSubtitleStyle()
                                        player = exo
                                        if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: view_bound page=${page + 1} loaded=$loadedIndex") }
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (!firstFrameRendered) {
                                DramaCover(
                                    url = displayDrama.cover,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .noRippleClickable {
                                        if (suppressNextPlaybackToggle) {
                                            suppressNextPlaybackToggle = false
                                        } else if (isPlaying) {
                                            exo.pause()
                                        } else {
                                            if (BuildConfig.SHOW_LOG) { CoreLogger.d("EpisodeSwitch: play_tap page=$currentIndex loaded=$loadedIndex buffering=$isBuffering firstFrame=$firstFrameRendered") }
                                            exo.play()
                                        }
                                    },
                            )
                        }
                    }
                }

                if (!inPip) {
                    // one 88dp top mask and one 92dp bottom mask.
                    // Keep these scoped to the video; the episode strip below stays opaque black.
                    if (chromeAlpha > 0.01f) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(88.dp)
                                .graphicsLayer { alpha = chromeAlpha }
                                .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.4f), 1f to Color.Transparent))
                        )
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(PlayerBottomScrimHeight)
                                .graphicsLayer { alpha = chromeAlpha }
                                .background(Brush.verticalGradient(0f to Color.Transparent, 1f to PlayerScrimBottom))
                        )
                    }

                    // 中央播放/暂停按钮（仅视觉，点击落到下层切换层）
                    val centerAlpha = (if (!isPlaying) 1f else pauseFlash.value) * chromeAlpha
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

                    // 标题 / 简介 / 进度条（叠在视频底部；标题右侧避让操作栏）
                    BottomPanel(
                        title = displayDrama.title,
                        description = displayDrama.description,
                        subtitleText = subtitleText,
                        currentIndex = currentIndex,
                        positionMs = positionMs,
                        bufferedPositionMs = bufferedPositionMs,
                        durationMs = durationMs,
                        isBuffering = isBuffering,
                        onSeek = if (hasLoadedMedia && loadedIndex == currentIndex &&
                            !fullscreenAdShowing && !episodeTransitionAd && !inPip &&
                            exo.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) && exo.isCurrentMediaItemSeekable
                        ) ({ target -> exo.seekTo(target); positionMs = target }) else null,
                        onOpenDetail = { navigator.openDramaDetail(dramaId) },
                        chromeAlpha = chromeAlpha,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )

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
                                dramaId = drama.id,
                                isFavorited = next,
                                sourcePage = ReelPerksAnalytics.Page.PLAYER,
                            )
                            engagement.toggleFavorite()
                        },
                        onToggleLike = {
                            val next = !liked
                            ReelPerksAnalytics.likeToggle(
                                dramaId = drama.id,
                                isLiked = next,
                                sourcePage = ReelPerksAnalytics.Page.PLAYER,
                            )
                            engagement.toggleLike()
                        },
                        onMore = { sheet = PlayerSheet.More },
                        actionsAlpha = chromeAlpha,
                    )
                }
            }

            // 剧集入口：位于视频区下方的黑底条
            if (!inPip) {
                EpisodesEntry(
                    progress = episodeProgress,
                    onOpenEpisodes = { sheet = PlayerSheet.Episodes },
                )
                // 剧集入口下方、系统导航栏之上常驻的原生广告条，每 30s 自动换一条。
                // 无填充时 0 高度不占位；navigationBarsPadding 从剧集条下移到这里，
                // 让广告落在剧集条与手势条之间（与主框架 BottomBar 的处理一致）。
                NativeAdBar(
                    position = AdPositions.PLAYER_NATIVE,
                    refreshIntervalMs = PlayerNativeAdRefreshIntervalMillis,
                    refreshOnForeground = false,
                    modifier = Modifier.navigationBarsPadding(),
                )
            }
        }

        if (!inPip) {
            // 顶栏（覆盖全屏顶部）
            if (chromeAlpha > 0.01f) {
                TopBar(
                    episodeText = stringResource(R.string.player_episode_heading, episodeProgress),
                    // 右侧仅展示巴西提现进度浮窗；非巴西区不再回落展示营销微标。
                    withdrawHint = withdrawHintController.takeIf { moneyEnabled },
                    onBack = onBack,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .graphicsLayer { alpha = chromeAlpha },
                )
            }

            // 左上角金钱徽标（设计稿 2146:100）：环形倒计时 + 环内金币。
            // 从右侧操作栏移到左上角独立常驻（不随 chrome 淡入淡出），默认位置对齐设计稿 x=16 / y=197。
            // 支持整屏拖拽（置于所有覆盖层之后 → 层级最高），位置持久化、下次进入播放器恢复。
            if (moneyEnabled && reward.durationMillis > 0L) {
                DraggableRewardBadge(
                    elapsedMillis = reward.elapsedMillis,
                    durationMillis = reward.durationMillis,
                    ready = rewardReady,
                    onClaim = onClaimReward,
                )
            }
        }
    }

    // —— 弹框 ——
    when (sheet) {
        PlayerSheet.Episodes -> EpisodesSheet(
            totalEpisodes = displayDrama.episodes,
            currentIndex = currentIndex,
            maxUnlockedIndex = maxUnlocked,
            onSelect = { index ->
                if (index != currentIndex) {
                    pendingSwitchMethod = ReelPerksAnalytics.SwitchMethod.PANEL
                }
                uiScope.launch { pagerState.animateScrollToPage(index - 1) }
                sheet = PlayerSheet.None
            },
            onDismiss = { sheet = PlayerSheet.None },
        )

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
            onSelect = { qualityState.value = it; sheet = PlayerSheet.None }, // 仅 UI，不切实际码率
            onDismiss = { sheet = PlayerSheet.None },
        )

        PlayerSheet.Speed -> SpeedSheet(
            current = effectiveSpeed,
            onSelect = {
                speed = it
                exo.setPlaybackSpeed(it)
                if (speedOverride != null) speedDebugSettings.setOverride(it)
                sheet = PlayerSheet.None
            },
            onDismiss = { sheet = PlayerSheet.More },
        )

        PlayerSheet.None -> Unit
    }

    val autoPopupAmount = autoPopupRewardAmount
    val autoPopupVisible = playbackResumed && !episodeTransitionAd && autoPopupTrigger != null && autoPopupAmount != null
    LaunchedEffect(autoPopupVisible, isPlaying) {
        if (autoPopupVisible && isPlaying) {
            exo.pause()
        }
    }
    // 等本轮奖励金额预抽完成后上报曝光；同一次 trigger 只会得到一个固定金额。
    LaunchedEffect(autoPopupTrigger, autoPopupAmount) {
        if (autoPopupTrigger != null && autoPopupAmount != null) {
            val isCycleMode = autoPopupTrigger == PlayerAutoClaimPopupTrigger.EPISODE_INTERVAL
            ReelPerksAnalytics.rewardPopupShow(
                popTriggerMode = autoPopupTrigger.analyticsValue,
                cycleUnclaimNum = autoClaimPopupController.unclaimedEpisodeCount.takeIf {
                    isCycleMode
                },
                cycleConfigN = autoClaimPopupController.config.episodeInterval.takeIf {
                    isCycleMode
                },
            )
        }
    }
    if (autoPopupVisible && autoPopupTrigger != null && autoPopupAmount != null) {
        PlayerAutoClaimProgressDialog(
            rewardAmount = autoPopupAmount.toDouble(),
            onClaim = { source, countdownRemain ->
                ReelPerksAnalytics.rewardPopupClaimClick(
                    popTriggerMode = autoPopupTrigger.analyticsValue,
                    countdownRemain = countdownRemain,
                    clickTriggerType = source.analyticsValue,
                )
                autoClaimPopupController.dismiss()
                claimRing(autoPopupAmount, true)
            },
            onQuit = {
                autoClaimPopupController.dismiss()
                autoPopupRewardAmount = null
                if (!playerReleased.get() && !activityContext.isInPip()) {
                    exo.play()
                }
            },
        )
    }
}

/* --------------------------------- 顶栏 --------------------------------- */

@Composable
private fun TopBar(
    episodeText: String,
    withdrawHint: PlayerWithdrawHintController?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .padding(start = 6.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.sunset_player_back),
            contentDescription = stringResource(R.string.cd_back),
            tint = Color.Unspecified,
            modifier = Modifier
                .size(40.dp)
                .noRippleClickable(onClick = onBack)
                .mirrorPlayerArrow()
                .padding(4.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = episodeText,
            color = Color.White,
            style = TextStyle(shadow = with(LocalDensity.current) {
                Shadow(Color(0x5C000000), Offset(0f, 1.dp.toPx()), 4.dp.toPx())
            }),
            fontSize = 16.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        // 右侧：有提现进度可提醒时（巴西）展示浮窗；非巴西 / 无可提醒档位不展示。
        if (withdrawHint?.hint != null) {
            PlayerWithdrawHintFloat(controller = withdrawHint)
        }
    }
}

/* ------------------------------- 右侧操作栏 ------------------------------- */

@Composable
internal fun BoxScope.ActionRail(
    favorites: String,
    likes: String,
    favorited: Boolean,
    liked: Boolean,
    showCoin: Boolean,
    rewardElapsedMillis: Long,
    rewardDurationMillis: Long,
    onToggleFavorite: () -> Unit,
    onToggleLike: () -> Unit,
    onMore: () -> Unit,
    rewardReady: Boolean = false,
    onClaimReward: () -> Unit = {},
    actionsAlpha: Float = 1f,
) {
    Column(
        // axis 33dp from the right edge,
        // with the More icon centered about 130dp above the progress track.
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 13.dp, bottom = PlayerProgressBarHeight / 2 + 90.dp)
            .width(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RailActionGap),
    ) {
        if (showCoin) {
            // 环形进度满即「可领取」：点击徽标手动领取（广告→弹框→关闭后归零下一轮）。
            RewardBadge(
                elapsedMillis = rewardElapsedMillis,
                durationMillis = rewardDurationMillis,
                ready = rewardReady,
                onClaim = onClaimReward,
            )
        }
        RailToggle(
            iconRes = R.drawable.ic_player_like_outline,
            selectedIconRes = R.drawable.ic_player_like_selected,
            label = likes,
            contentDesc = stringResource(R.string.cd_like),
            selected = liked,
            alpha = actionsAlpha,
            enabled = actionsAlpha > 0.01f,
            onToggle = onToggleLike,
        )
        RailToggle(
            iconRes = R.drawable.ic_player_favorite_outline,
            selectedIconRes = R.drawable.ic_player_favorite_selected,
            label = favorites,
            contentDesc = stringResource(R.string.cd_favorite),
            selected = favorited,
            alpha = actionsAlpha,
            enabled = actionsAlpha > 0.01f,
            onToggle = onToggleFavorite,
        )
        RailItem(
            iconRes = R.drawable.ic_player_more_custom,
            label = stringResource(R.string.cd_more),
            contentDesc = stringResource(R.string.cd_more),
            alpha = actionsAlpha,
            enabled = actionsAlpha > 0.01f,
            onClick = onMore,
        )
    }
}

/** 播放器 UI 偏好的 SharedPreferences 文件与键：奖励徽标拖拽位置（dp 存储，跨密度更稳）。 */
private const val PlayerUiPrefsName = "player_ui"
private const val KeyRewardBadgeXDp = "reward_badge_x_dp"
private const val KeyRewardBadgeYDp = "reward_badge_y_dp"

/**
 * 读取金钱徽标上次拖拽保存的位置（dp → px），无记录时返回默认位（左缘 16dp、状态栏下 153dp）。
 * [DraggableRewardBadge] 使用此位置，保证重进播放器后恢复上次拖拽位置。
 */
private fun rewardBadgeRestingPosition(
    prefs: SharedPreferences,
    density: Density,
    statusBarPx: Int,
): Offset {
    val savedX = prefs.getFloat(KeyRewardBadgeXDp, Float.NaN)
    val savedY = prefs.getFloat(KeyRewardBadgeYDp, Float.NaN)
    return with(density) {
        if (!savedX.isNaN() && !savedY.isNaN()) {
            Offset(savedX.dp.toPx(), savedY.dp.toPx())
        } else {
            Offset(16.dp.toPx(), statusBarPx + 153.dp.toPx())
        }
    }
}

/**
 * [RewardBadge] 的可拖拽宿主：铺满播放器的定位层内按绝对 offset 摆放徽标，可在整屏范围内任意
 * 拖动（钳制在屏幕边界内）；松手后把位置以 dp 写入 SharedPreferences，下次进入播放器恢复原位。
 * 默认位置与原静态摆放一致（左缘 16dp、状态栏下 153dp）。轻点不受影响，仍走徽标自身的领取点击。
 */
@Composable
internal fun DraggableRewardBadge(
    elapsedMillis: Long,
    durationMillis: Long,
    ready: Boolean,
    onClaim: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val prefs = remember(context) {
        context.getSharedPreferences(PlayerUiPrefsName, Context.MODE_PRIVATE)
    }
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val parentWidth = constraints.maxWidth
        val parentHeight = constraints.maxHeight
        var badgeSize by remember { mutableStateOf(IntSize.Zero) }
        // 位置以定位层左上角为原点（px）。优先取持久化的上次位置，无记录用默认位。
        var position by remember {
            mutableStateOf(rewardBadgeRestingPosition(prefs, density, statusBarPx))
        }
        // 钳制到屏幕内：拖动与摆放都过一遍，屏幕尺寸变化（如分屏）时旧位置也不会跑出界。
        fun clamped(p: Offset) = Offset(
            p.x.coerceIn(0f, (parentWidth - badgeSize.width).coerceAtLeast(0).toFloat()),
            p.y.coerceIn(0f, (parentHeight - badgeSize.height).coerceAtLeast(0).toFloat()),
        )

        fun persist() {
            val p = clamped(position)
            with(density) {
                prefs.edit()
                    .putFloat(KeyRewardBadgeXDp, p.x.toDp().value)
                    .putFloat(KeyRewardBadgeYDp, p.y.toDp().value)
                    .apply()
            }
        }
        RewardBadge(
            elapsedMillis = elapsedMillis,
            durationMillis = durationMillis,
            ready = ready,
            onClaim = onClaim,
            modifier = Modifier
                .offset {
                    val p = clamped(position)
                    IntOffset(p.x.roundToInt(), p.y.roundToInt())
                }
                .onSizeChanged { badgeSize = it }
                .pointerInput(parentWidth, parentHeight) {
                    detectDragGestures(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            position = clamped(position + dragAmount)
                        },
                        onDragEnd = { persist() },
                        onDragCancel = { persist() },
                    )
                },
        )
    }
}

/**
 * 播放器和 For U 共用的金币奖励徽标（V1.0.1）。
 *
 * - 52dp control: semi-transparent backing + violet progress arc (clockwise from 12 o'clock).
 * - 进度弧按 [durationMillis] 一轮计时；播放暂停时停住。满 100% 即 [ready]，点击徽标手动领取。
 * - 中心金币常驻呼吸缩放，可领取时额外提亮。
 */
@Composable
private fun RewardBadge(
    elapsedMillis: Long,
    durationMillis: Long,
    ready: Boolean,
    onClaim: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ringProgress = if (durationMillis <= 0L) 0f
        else (elapsedMillis.toFloat() / durationMillis).coerceIn(0f, 1f)

    val loop = rememberInfiniteTransition(label = "rewardLoop")
    // 常驻轻呼吸：仅缓慢缩放，去掉旋转摆动（旋转的钞票看起来很怪）。
    val pulse by loop.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "rewardPulse",
    )
    // 雷电相位：满档时循环，驱动弧段错峰闪现与换形（参考提现页雷电效果）
    val lightningPhase by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 2000, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "lightningPhase",
    )
    // 抛出进度 0→1（静止时停在 0）；底叠发力下蹲回弹。
    val cashToss = remember { Animatable(0f) }
    val restRecoil = remember { Animatable(1f) }

    LaunchedEffect(ready) {
        if (ready) {
            while (true) {
                // 抛出瞬间：底下那叠钱先轻微下蹲再回弹，制造「发力抛出」的手感。
                val recoilJob = launch {
                    restRecoil.snapTo(1f)
                    restRecoil.animateTo(0.86f, tween(durationMillis = 110, easing = FastOutSlowInEasing))
                    restRecoil.animateTo(
                        1f,
                        spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium,
                        ),
                    )
                }
                // 线性时间推进 + 对称抛物线位移 = 恒定重力下的真实抛物运动（起飞快、顶点慢、回落快）。
                cashToss.snapTo(0f)
                cashToss.animateTo(
                    1f,
                    tween(durationMillis = RewardCashTossDurationMillis, easing = LinearEasing),
                )
                recoilJob.join()
                delay(RewardCashTossLoopPauseMillis)
            }
        } else {
            cashToss.snapTo(0f)
            restRecoil.snapTo(1f)
        }
    }

    Box(
        modifier = modifier
            .size(52.dp)
            // 仅在满格可领取时可点；点击走「配置广告 → 弹框 → 关闭后归零下一轮」。
            .then(if (ready) Modifier.noRippleClickable(onClick = onClaim) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        // 环 + 底叠为底层，抛出的金币画在它们之后（最上层），避免被环圈遮住。
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 4.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                val topLeft = Offset(inset, inset)

                // V1.0.1 的 52dp 控件包含完整的背景和进度弧。
                drawCircle(
                    color = Color.Black.copy(alpha = 0.38f),
                    radius = 26.dp.toPx(),
                )
                drawCircle(
                    color = PlayerProgress.copy(alpha = 0.25f),
                    radius = (52.dp.toPx() - stroke) / 2f,
                )
                // Completed progress remains a precise violet arc from 12 o'clock.
                if (ringProgress > 0f) {
                    drawArc(
                        color = PlayerProgress,
                        startAngle = -90f,
                        sweepAngle = 360f * ringProgress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }

                // 雷电效果：画在进度弧之上，锯齿电弧包裹住进度条（避免被环遮住）
                if (ready) {
                    val radius = (size.width - stroke) / 2f
                    drawRewardLightning(
                        phase = lightningPhase,
                        radius = radius,
                        centerX = center.x,
                        centerY = center.y,
                    )
                }
            }
            // Figma 的 38dp 金币图层居中放置。
            Image(
                painter = painterResource(R.drawable.sunset_coin),
                contentDescription = null,
                modifier = Modifier
                    .size(38.dp)
                    .graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse * restRecoil.value
                        transformOrigin = TransformOrigin(0.5f, 1f) // 以底边为支点下蹲
                    },
            )
        }
        // 抛出的那叠钱：从底叠里「跃出」走一条抛物线再落回，循环提示可领取。
        // 放在最后绘制 → 始终盖在环圈之上，飞行全程不被遮挡。
        if (cashToss.value > 0f) {
            RewardCashToss(
                progress = cashToss.value,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        // 达到配置时长后，环底显示可领取提示。
        if (ready) {
            ClaimPill(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 4.dp),
            )
        }
    }
}

/**
 * 「可领取」状态下挂在环底的金色「Claim」药丸（设计稿 2146:180）。
 * 金黄水平渐变 + 白描边 + 金褐投影 + 红字，自适应文案宽度（多语言下不挤）。
 */
@Composable
private fun ClaimPill(modifier: Modifier = Modifier) {
    val pill = RoundedCornerShape(percent = 50)
    // 文字自适应：在药丸可用宽度内，从上限 10sp 逐步缩小到刚好放下，
    // 避免长文案（如葡语 "Resgatar"）被 maxLines=1 截断。
    var fontSize by remember { mutableStateOf(10.sp) }
    var measured by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            // 固定 19dp 高（对齐设计稿 48×19），靠固定高度而非内边距撑开，避免药丸过厚。
            .height(19.dp)
            .shadow(3.dp, pill, spotColor = Color(0xFF81721F), ambientColor = Color(0xFF81721F))
            .clip(pill)
            .background(Brush.horizontalGradient(listOf(Color(0xFFFBE35C), Color(0xFFFBDC4C))))
            .border(1.dp, Color.White, pill)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.tasks_claim),
            color = Color(0xFFF62116),
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            // 测量收敛前先不绘制，避免大字闪一帧。
            modifier = Modifier.drawWithContent { if (measured) drawContent() },
            onTextLayout = { result ->
                if (result.hasVisualOverflow && fontSize.value > 7f) {
                    fontSize = (fontSize.value - 0.5f).sp
                } else {
                    measured = true
                }
            },
        )
    }
}

/**
 * 「可领取」时从底叠跃出的几叠钱：多叠错峰抛物线（上抛 → 顶点 → 回落）形成喷泉感。
 * 用整轮进度 [progress] 驱动，每叠按自身 delay 截取局部时间走完整段抛物线，自然顺滑。
 */
@Composable
private fun RewardCashToss(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    RewardCashTossSpecs.forEach { spec ->
        // 把整轮进度映射到该叠的「本地时间」：delay 前还没起飞，delay 后用剩余时间走完一段抛物线。
        val span = 1f - spec.delay
        val t = if (span <= 0f) 0f else ((progress - spec.delay) / span).coerceIn(0f, 1f)
        if (t <= 0f || t >= 1f) return@forEach
        val arc = 4f * t * (1f - t)                 // 0→1→0 对称抛物线，顶点在 t=0.5
        // 起飞淡入、回落淡出，避免突兀出现/消失。
        val alpha = when {
            t < 0.16f -> t / 0.16f
            t > 0.74f -> (1f - t) / 0.26f
            else -> 1f
        }.coerceIn(0f, 1f)
        val scale = 1f + 0.12f * arc                // 升空略放大，回落收回
        Image(
            painter = painterResource(R.drawable.tasks_checkin_floating_coin),
            contentDescription = null,
            modifier = modifier
                .size(spec.size)
                .graphicsLayer {
                    translationY = -spec.peakHeight.toPx() * arc
                    translationX = spec.driftX.toPx() * t
                    rotationZ = spec.spin * t
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                },
        )
    }
}

/** 可切换的操作项（收藏 / 点赞）：原色状态图 + 点按回弹放大。 */
@Composable
internal fun RailToggle(
    iconRes: Int,
    selectedIconRes: Int,
    label: String,
    contentDesc: String,
    selected: Boolean,
    alpha: Float = 1f,
    enabled: Boolean = true,
    onToggle: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pop = remember { Animatable(1f) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RailIconLabelGap),
        modifier = Modifier
            .graphicsLayer { this.alpha = alpha }
            .then(
                if (enabled) {
                    Modifier.noRippleClickable {
                        onToggle()
                        scope.launch {
                            pop.snapTo(0.7f)
                            pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
                        }
                    }
                } else {
                    Modifier
                }
            ),
    ) {
        Box(
            modifier = Modifier
                .size(RailIconSize)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(if (selected) selectedIconRes else iconRes),
                contentDescription = contentDesc,
                modifier = Modifier.size(32.dp),
            )
        }
        Text(text = label, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
internal fun RailItem(
    iconRes: Int,
    label: String,
    contentDesc: String,
    iconOffsetY: Dp = 0.dp,
    alpha: Float = 1f,
    enabled: Boolean = true,
    onClick: () -> Unit = {},
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RailIconLabelGap),
        modifier = Modifier
            .graphicsLayer { this.alpha = alpha }
            .then(if (enabled) Modifier.noRippleClickable(onClick = onClick) else Modifier),
    ) {
        Box(
            modifier = Modifier
                .size(RailIconSize)
                .offset(y = iconOffsetY),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = contentDesc,
                modifier = Modifier.size(32.dp),
            )
        }
        com.kineticafeel.shortdrama.ui.components.FittedAmountText(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.width(40.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/* --------------------------------- 底部 --------------------------------- */

@Composable
private fun BottomPanel(
    title: String,
    description: String,
    subtitleText: String,
    currentIndex: Int,
    positionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    isBuffering: Boolean,
    onSeek: ((Long) -> Unit)?,
    onOpenDetail: () -> Unit,
    chromeAlpha: Float,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (subtitleText.isNotBlank()) {
            val subtitleEndPadding = if (chromeAlpha > 0.01f) 74.dp else 16.dp
            PlayerSubtitleOverlay(
                text = subtitleText,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = subtitleEndPadding),
            )
        }

        if (chromeAlpha > 0.01f) {
            // 标题 / 简介 右边界避让右侧操作栏（操作栏占右侧 ~48dp，留出间隙 → 右内距 74dp）
            PlayerTitlePanel(
                title = title,
                description = description,
                onOpenDetail = onOpenDetail,
                modifier = Modifier
                    .graphicsLayer { alpha = chromeAlpha }
                    .padding(start = 16.dp, end = 74.dp),
            )
        }

        PlayerProgressBar(
            positionMs = positionMs,
            bufferedPositionMs = bufferedPositionMs,
            durationMs = durationMs,
            isBuffering = isBuffering,
            episodeKey = currentIndex,
            onSeek = onSeek,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/** 播放页剧集入口，与顶栏共用同一份集数进度。 */
@Composable
private fun EpisodesEntry(progress: String, onOpenEpisodes: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .height(44.dp)
            .clip(shape)
            .background(Color(0x21FFFFFF))
            .border(0.8.dp, Color(0x1FFFFFFF), shape)
            .noRippleClickable(onClick = onOpenEpisodes)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.sunset_player_episodes), null, Modifier.size(22.dp), tint = Color.Unspecified)
        Text(
            text = stringResource(R.string.episodes_title),
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            color = Color.White,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = progress,
            color = Color(0xFFE3DBD8),
            fontSize = 13.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Icon(painterResource(R.drawable.sunset_player_next), null, Modifier.size(22.dp).mirrorPlayerArrow(), tint = Color.Unspecified)
    }
}

/* -------------------------------- 工具函数 -------------------------------- */

/** 无水波纹点击。 */
fun Modifier.noRippleClickable(onClick: () -> Unit): Modifier = this.then(
    Modifier.clickable(interactionSource = null, indication = null, onClick = onClick)
)

private fun PlaybackException.isRecoverableNetworkSourceError(): Boolean {
    if (errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
        errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
    ) {
        return true
    }
    return cause.hasCause<SSLException>() ||
        cause.hasCause<EOFException>()
}

private inline fun <reified T : Throwable> Throwable?.hasCause(): Boolean {
    var current = this
    while (current != null) {
        if (current is T) return true
        current = current.cause
    }
    return false
}

/* -------------------------------- 奖励环雷电效果 -------------------------------- */

/** GLSL 风格哈希：把整数种子散列到 [0,1)，让每次闪电生成不同的锯齿形状。 */
private fun rewardBoltHash(seed: Int): Float {
    val x = sin(seed * 12.9898f) * 43758.5469f
    return x - floor(x)
}

/**
 * 在环形进度周围迸发电光弧段，缠绕包裹进度环。
 * 参考提现页 drawTierLightning，把直线轨道改为环形：多道短电弧错峰闪现于环不同处，
 * 端点贴回环、中段凸起 → 像电流从环上跳起又落回；三层描边（宽淡蓝外发光 → 中蓝 → 白亮芯）制造立体辉光。
 */
private fun DrawScope.drawRewardLightning(
    phase: Float,
    radius: Float,
    centerX: Float,
    centerY: Float,
) {
    val arcCount = 3                        // 3 道错峰电弧，分布在环周不同处
    val segs = 12                           // 每道弧的锯齿段数
    val amp = 3.dp.toPx()                   // 径向锯齿振幅（缠绕在环描边上下）
    val arcSpan = (PI / 2.4).toFloat()      // 每道弧覆盖角跨度（~75°）
    val flashesPerCycle = 2

    repeat(arcCount) { b ->
        val local = (phase + b.toFloat() / arcCount) % 1f
        val slot = (local * flashesPerCycle).toInt()
        val frac = local * flashesPerCycle - slot
        val on = 0.5f
        if (frac > on) return@repeat
        val a = sin(PI * (frac / on)).toFloat()      // 平滑淡入淡出亮度包络
        if (a < 0.04f) return@repeat
        val seed = b * 131 + slot * 53

        // 弧起始角：基础均布 + 每次闪现的随机偏移，让电弧在环上不同处放电
        val base = (b.toFloat() / arcCount) * 2f * PI.toFloat()
        val startAngle = base + (rewardBoltHash(seed) - 0.5f) * arcSpan

        val path = Path()
        for (k in 0..segs) {
            val tt = k / segs.toFloat()
            val ang = startAngle + arcSpan * tt
            val edge = sin(PI * tt).toFloat()        // 0→1→0：两端收窄贴回环，中段凸起
            val jitter = (rewardBoltHash(seed + k * 17) - 0.5f) * 2f * amp * edge
            val r = radius + jitter
            val x = centerX + r * cos(ang)
            val y = centerY + r * sin(ang)
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        // 三层描边制造立体辉光：宽淡蓝外发光 → 中蓝 → 白亮芯
        drawPath(
            path = path,
            color = Color(0xFF9BDBFF).copy(alpha = 0.22f * a),
            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = path,
            color = Color(0xFF9BDBFF).copy(alpha = 0.5f * a),
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = path,
            color = Color.White.copy(alpha = 0.9f * a),
            style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
