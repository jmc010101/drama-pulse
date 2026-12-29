package com.kineticafeel.shortdrama.ui.screens.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.data.PlaybackRepository
import com.kineticafeel.shortdrama.i18n.dramaLocale
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.DramaCover
import com.kineticafeel.shortdrama.ui.components.DramaGrid
import com.kineticafeel.shortdrama.ui.components.NowPlayingEqualizer
import com.kineticafeel.shortdrama.ui.components.formatEpisodeNumber
import com.kineticafeel.shortdrama.ui.components.formatEpisodeRange
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.PlayerControlPurple
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.EpisodeLockedText
import com.kineticafeel.shortdrama.ui.theme.ScrimBlack50
import com.kineticafeel.shortdrama.ui.theme.ScrimBlack70
import com.kineticafeel.shortdrama.ui.theme.SearchHint
import com.kineticafeel.shortdrama.ui.theme.SheetRangeInactive
import com.kineticafeel.shortdrama.ui.theme.SheetRowBg
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.WhiteAlpha10

private const val RANGE_SIZE = 30
private val TagText = Color(0xFFD9D9D9)

/**
 * 短剧详情页（复刻设计稿 1119-339）：由播放页/推荐流点标题进入。
 *
 * 结构：顶部背景封面 + 返回；头部（封面缩略图 + 标题 + 播放量）；题材标签；简介；
 * 「Episodes」分段 + 横向集数格；「More Like This」3 列网格（复用 [DramaGrid]）。
 *
 * 集数格 / 推荐卡点击进入播放页（[com.kineticafeel.shortdrama.ui.navigation.AppNavigator.openPlayer]，
 * 起始集仍由播放缓存决定）。
 */
@Composable
fun DramaDetailScreen(
    dramaId: String,
    onBack: () -> Unit,
) {
    val navigator = LocalAppNavigator.current
    val context = LocalContext.current
    val appLanguageTag = LocalAppLanguage.current.dramaLocale()
    val repo = remember(context) { DramaRepository.get(context) }
    val contentChannel by DramaContentChannelController.channel.collectAsState()
    val playbackRepo = remember { PlaybackRepository.create(context) }
    val scrollState = rememberScrollState()
    val impressedContent = remember { mutableSetOf<String>() }

    TrackReelPerksPage(ReelPerksAnalytics.Page.DRAMA_DETAIL)

    // 已解锁集数（与播放器剧集弹框同源），用于把未解锁集置灰。
    val playbackState by playbackRepo.observeDrama(dramaId).collectAsState(initial = null)
    val maxUnlocked = playbackState?.maxUnlockedIndex ?: 1
    // 正在看的集（返回详情时据此刷新「正在播放」高亮）；无记录默认第 1 集
    val currentEpisode = playbackState?.lastEpisodeIndex ?: 1

    var dramaState by remember(dramaId, appLanguageTag) {
        mutableStateOf(repo.cachedDrama(dramaId, locale = appLanguageTag))
    }
    var others by remember(appLanguageTag, contentChannel) { mutableStateOf<List<Drama>>(emptyList()) }
    var loadFailed by remember(dramaId, appLanguageTag) { mutableStateOf(false) }

    LaunchedEffect(dramaId, appLanguageTag) {
        repo.cachedDetail(dramaId, locale = appLanguageTag)?.let { dramaState = it.first }
        runCatching { repo.detail(dramaId, locale = appLanguageTag, forceRefresh = true).first }
            .onSuccess { dramaState = it }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                if (it is com.kineticafeel.shortdrama.data.net.DramaApiException && it.code == 40402) dramaState = null
                loadFailed = true
            }
    }
    LaunchedEffect(dramaId, appLanguageTag, contentChannel) {
        repo.cachedHomeFeed(locale = appLanguageTag)?.let { list -> others = list.filter { it.id != dramaId }.take(9) }
        runCatching { repo.homeFeed(locale = appLanguageTag) }
            .onSuccess { list -> others = list.filter { it.id != dramaId }.take(9) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    val drama = dramaState
    if (drama == null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(BackgroundBlack),
            contentAlignment = Alignment.Center,
        ) {
            if (!loadFailed) CircularProgressIndicator(color = Color.White)
            else Text(text = stringResource(R.string.drama_load_failed), color = SearchHint, fontSize = 14.sp)
        }
        return
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(BackgroundBlack),
    ) {
        // 入场进度 0→1：内容就绪后启动一次，各块按 index 错峰「上浮 + 淡入」
        val enter = remember(dramaId) { Animatable(0f) }
        LaunchedEffect(dramaId) {
            enter.animateTo(1f, tween(durationMillis = 620, easing = FastOutSlowInEasing))
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
        ) {
            HeaderSection(
                drama = drama,
                onBack = onBack,
                modifier = Modifier.cascadeIn(enter.value, index = 0),
            )

            Spacer(Modifier.height(8.dp))

            EpisodesSection(
                drama = drama,
                maxUnlockedIndex = maxUnlocked,
                currentEpisode = currentEpisode,
                onOpenPlayer = {
                    navigator.openPlayer(
                        dramaId = dramaId,
                        source = ReelPerksAnalytics.PlaySource.DETAIL,
                    )
                },
                onOpenEpisode = { ep ->
                    ReelPerksAnalytics.contentClick(
                        dramaId = dramaId,
                        contentType = ReelPerksAnalytics.ContentType.DETAIL_EPISODE,
                        sourcePage = ReelPerksAnalytics.Page.DRAMA_DETAIL,
                        position = ep,
                    )
                    navigator.openPlayer(
                        dramaId = dramaId,
                        startEpisode = ep,
                        source = ReelPerksAnalytics.PlaySource.DETAIL,
                    )
                },
                onEpisodeImpression = { ep ->
                    val key = "episode:$ep"
                    if (impressedContent.add(key)) {
                        ReelPerksAnalytics.contentImpression(
                            dramaId = dramaId,
                            contentType = ReelPerksAnalytics.ContentType.DETAIL_EPISODE,
                            sourcePage = ReelPerksAnalytics.Page.DRAMA_DETAIL,
                            position = ep,
                        )
                    }
                },
                modifier = Modifier
                    .cascadeIn(enter.value, index = 1)
                    .padding(horizontal = 16.dp),
            )

            Spacer(Modifier.height(28.dp))

            Column(
                modifier = Modifier
                    .cascadeIn(enter.value, index = 2)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = stringResource(R.string.more_like_this),
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                DramaGrid(
                    dramas = others,
                    onOpen = { item ->
                        val position = others.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                        ReelPerksAnalytics.contentClick(
                            dramaId = item.id,
                            contentType = ReelPerksAnalytics.ContentType.RECOMMEND,
                            sourcePage = ReelPerksAnalytics.Page.DRAMA_DETAIL,
                            position = position,
                        )
                        navigator.openPlayer(
                            dramaId = item.id,
                            source = ReelPerksAnalytics.PlaySource.RECOMMEND,
                        )
                    },
                    onImpression = { item, position ->
                        val key = "recommend:${item.id}:$position"
                        if (impressedContent.add(key)) {
                            ReelPerksAnalytics.contentImpression(
                                dramaId = item.id,
                                contentType = ReelPerksAnalytics.ContentType.RECOMMEND,
                                sourcePage = ReelPerksAnalytics.Page.DRAMA_DETAIL,
                                position = position,
                            )
                        }
                    },
                )
            }

            Spacer(Modifier.height(32.dp).navigationBarsPadding())
        }
    }
}

/**
 * 入场级联：把 [progress]（0→1，全页统一进度）按 [index] 切出一段错峰窗口，
 * 每块在自己的窗口内「上浮 [riseDp] + 淡入」。走 graphicsLayer，不触发布局。
 */
private fun Modifier.cascadeIn(
    progress: Float,
    index: Int,
    perItemDelay: Float = 0.12f,
    window: Float = 0.55f,
    riseDp: Float = 24f,
): Modifier = this.graphicsLayer {
    val start = index * perItemDelay
    val local = ((progress - start) / window).coerceIn(0f, 1f)
    // ease-out，让收尾更柔
    val eased = 1f - (1f - local) * (1f - local)
    alpha = eased
    translationY = (1f - eased) * riseDp.dp.toPx()
}

/* ---------------------------- 头部（背景封面 + 信息） ---------------------------- */

@Composable
private fun HeaderSection(drama: Drama, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth()) {
        // 背景封面
        DramaCover(
            url = drama.cover,
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp),
        )
        // 整体均匀压暗：封面纹理较亮时，保证标题 / 浏览量 / 标签在其上清晰可读（对齐设计稿）
        Box(
            Modifier
                .fillMaxWidth()
                .height(360.dp)
                .background(ScrimBlack50),
        )
        // 底部渐隐到背景色，使封面与下方内容自然衔接
        Box(
            Modifier
                .fillMaxWidth()
                .height(360.dp)
                .background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to BackgroundBlack)),
        )
        // 顶部压暗（状态栏 + 返回区）：实压一段再渐隐，保证状态栏文字/返回键在亮封面上清晰（对齐设计稿）
        Box(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(
                    Brush.verticalGradient(
                        0f to ScrimBlack70,
                        0.5f to ScrimBlack50,
                        1f to Color.Transparent,
                    )
                ),
        )

        Column(
            Modifier
                .statusBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            // 返回
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.cd_back),
                    tint = Color.White,
                    modifier = Modifier
                        .size(24.dp)
                        .noRippleClickable(onClick = onBack),
                )
            }

            Spacer(Modifier.height(20.dp))

            // 封面缩略图 + 标题 + 播放量
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                DramaCover(
                    url = drama.cover,
                    contentDescription = null,
                    modifier = Modifier
                        .size(width = 87.dp, height = 119.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Column(
                    modifier = Modifier.height(119.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = drama.title,
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 26.sp,
                    )
                    Text(
                        text = stringResource(R.string.detail_views, drama.views),
                        color = SearchHint,
                        fontSize = 12.sp,
                    )
                }
            }

            if (drama.genres.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))

                // 题材标签
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    drama.genres.forEach { TagChip(it) }
                }

                Spacer(Modifier.height(16.dp))
            } else {
                Spacer(Modifier.height(16.dp))
            }

            // 简介
            Text(
                text = drama.description,
                color = TagText,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun TagChip(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(WhiteAlpha10)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, color = TagText, fontSize = 14.sp)
    }
}

/* -------------------------------- Episodes 区 -------------------------------- */

@Composable
private fun EpisodesSection(
    drama: Drama,
    maxUnlockedIndex: Int,
    currentEpisode: Int,
    onOpenPlayer: () -> Unit,
    onOpenEpisode: (Int) -> Unit,
    onEpisodeImpression: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rangeCount = (drama.episodes + RANGE_SIZE - 1) / RANGE_SIZE
    // 初始定位到「正在看的集」所在分段，保证返回时高亮项可见
    var selectedRange by remember(drama.id, currentEpisode) {
        mutableIntStateOf(((currentEpisode - 1) / RANGE_SIZE).coerceIn(0, rangeCount - 1))
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // 标题 + 总集数
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.episodes_title),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.noRippleClickable(onClick = onOpenPlayer),
            ) {
                Text(
                    text = stringResource(R.string.detail_episodes_total, drama.episodes),
                    color = Color(0xFFBBBBBB),
                    fontSize = 14.sp,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = Color(0xFFBBBBBB),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // 分段（1-30 | 31-60 …）
        if (rangeCount > 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                (0 until rangeCount).forEach { r ->
                    val start = r * RANGE_SIZE + 1
                    val end = minOf((r + 1) * RANGE_SIZE, drama.episodes)
                    val selected = r == selectedRange
                    Text(
                        text = formatEpisodeRange(start, end),
                        color = if (selected) PlayerControlPurple else SheetRangeInactive,
                        fontSize = 14.sp,
                        modifier = Modifier.noRippleClickable { selectedRange = r },
                    )
                    if (r < rangeCount - 1) {
                        Box(
                            Modifier
                                .height(12.dp)
                                .width(1.dp)
                                .background(SheetRangeInactive),
                        )
                    }
                }
            }
        }

        // 横向集数格
        val from = selectedRange * RANGE_SIZE + 1
        val to = minOf((selectedRange + 1) * RANGE_SIZE, drama.episodes)
        val cellScroll = rememberScrollState()
        val density = LocalDensity.current
        // 返回 / 切到当前集所在分段时，横向滚动到「正在播放」的格子（每格 62dp + 间距 8dp）
        LaunchedEffect(currentEpisode, selectedRange, from, to) {
            if (currentEpisode in from..to) {
                val stepPx = with(density) { (62.dp + 8.dp).toPx() }
                val target = ((currentEpisode - from) * stepPx).toInt()
                cellScroll.animateScrollTo(target.coerceIn(0, cellScroll.maxValue))
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(cellScroll),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            (from..to).forEach { ep ->
                LaunchedEffect(ep) { onEpisodeImpression(ep) }
                // 门控与播放器剧集弹框一致：只能点已解锁集；当前集播完后才开放下一集。
                EpisodeCell(
                    number = ep,
                    isCurrent = ep == currentEpisode,
                    locked = ep > maxUnlockedIndex,
                    onClick = { onOpenEpisode(ep) },
                )
            }
        }
    }
}

@Composable
private fun EpisodeCell(
    number: Int,
    isCurrent: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(width = 62.dp, height = 54.dp)
            .clip(shape)
            .background(if (isCurrent) PlayerControlPurple.copy(alpha = 0.16f) else SheetRowBg)
            .then(if (isCurrent) Modifier.border(1.dp, PlayerControlPurple, shape) else Modifier)
            .then(if (locked) Modifier else Modifier.noRippleClickable(onClick = onClick)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = formatEpisodeNumber(number),
            color = when {
                isCurrent -> PlayerControlPurple
                locked -> EpisodeLockedText
                else -> TextPrimary
            },
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (isCurrent) {
            NowPlayingEqualizer(
                color = PlayerControlPurple,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp),
            )
        }
    }
}
