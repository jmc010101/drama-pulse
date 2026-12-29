package com.kineticafeel.shortdrama.ui.screens.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.data.PlaybackRepository
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.dramaLocale
import com.kineticafeel.shortdrama.ui.components.DramaCover
import com.kineticafeel.shortdrama.ui.components.DramaGrid
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.SheetRowBg
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary

private const val RANGE_SIZE = 30
private const val PREVIEW_COUNT = 6

internal fun detailEpisodeRange(rangeIndex: Int, totalEpisodes: Int): IntRange {
    val first = rangeIndex * RANGE_SIZE + 1
    val last = minOf((rangeIndex + 1L) * RANGE_SIZE, totalEpisodes.toLong()).toInt()
    return first..last
}

internal fun reportDetailEpisodeImpressions(
    episodes: IntRange,
    impressedContent: MutableSet<String>,
    report: (Int) -> Unit,
) {
    for (ep in episodes) {
        if (impressedContent.add("episode:$ep")) report(ep)
    }
}

/** Sunset 剧集详情（2100:3464）。 */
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
    val impressedContent = remember(dramaId) { mutableSetOf<String>() }

    TrackReelPerksPage(ReelPerksAnalytics.Page.DRAMA_DETAIL)

    val playbackState by remember(playbackRepo, dramaId) {
        playbackRepo.observeDrama(dramaId)
    }.collectAsState(initial = null)
    val maxUnlocked = playbackState?.maxUnlockedIndex ?: 1
    // 正在看的集（返回详情时据此刷新「正在播放」高亮）；无记录默认第 1 集
    val currentEpisode = playbackState?.lastEpisodeIndex ?: 1

    var dramaState by remember(dramaId, appLanguageTag) {
        mutableStateOf(repo.cachedDrama(dramaId, locale = appLanguageTag))
    }
    var others by remember(dramaId, appLanguageTag, contentChannel) { mutableStateOf<List<Drama>>(emptyList()) }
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
            DetailBackButton(onBack, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 16.dp))
            if (!loadFailed) CircularProgressIndicator(color = TextPrimary)
            else Text(text = stringResource(R.string.drama_load_failed), color = TextSecondary, fontSize = 14.sp)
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
                .statusBarsPadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp),
        ) {
            DetailBackButton(onBack)
            HeaderSection(drama, Modifier.cascadeIn(enter.value, index = 0))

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
                onRangeImpression = { episodes ->
                    reportDetailEpisodeImpressions(episodes, impressedContent) { ep ->
                        ReelPerksAnalytics.contentImpression(
                            dramaId = dramaId,
                            contentType = ReelPerksAnalytics.ContentType.DETAIL_EPISODE,
                            sourcePage = ReelPerksAnalytics.Page.DRAMA_DETAIL,
                            position = ep,
                        )
                    }
                },
                modifier = Modifier.cascadeIn(enter.value, index = 1),
            )

            Spacer(Modifier.height(17.dp))

            if (others.isNotEmpty()) Column(
                modifier = Modifier.cascadeIn(enter.value, index = 2),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.more_like_this),
                    color = TextPrimary,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                DramaGrid(
                    dramas = others,
                    detailStyle = true,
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

            Spacer(Modifier.navigationBarsPadding().height(19.dp))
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

@Composable
private fun DetailBackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(top = 9.dp, bottom = 16.dp)
            .size(36.dp)
            .background(Color(0x6E180A0D), CircleShape)
            .border(0.85.dp, Color(0x30FFE3D8), CircleShape)
            .noRippleClickable(onBack),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.detail_back), stringResource(R.string.cd_back), Modifier.size(26.dp))
    }
}

// 把右下角投影到渐变轴上，卡片随内容伸缩时仍保持设计稿的渐变角度。
private fun Modifier.panelGradient(start: Color, end: Color, slope: Float) = drawWithCache {
    val axis = Offset(1f, slope)
    val extent = (size.width + size.height * slope) / axis.getDistanceSquared()
    val brush = Brush.linearGradient(listOf(start, end), end = axis * extent)
    onDrawBehind { drawRect(brush) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderSection(drama: Drama, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(17.dp)
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .panelGradient(Color(0xFF42211B), Color(0xFF21181B), slope = 0.693f)
                .border(1.dp, Color(0x85FFC386), shape)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DramaCover(
                url = drama.cover,
                contentDescription = null,
                modifier = Modifier.size(109.dp, 150.dp).clip(RoundedCornerShape(11.dp)),
            )
            Column(Modifier.weight(1f).padding(top = 6.dp)) {
                Text(
                    text = drama.title,
                    modifier = Modifier.heightIn(min = 59.dp).padding(bottom = 8.dp),
                    color = TextPrimary,
                    fontSize = 17.5.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 19.8.sp,
                )
                Text(
                    text = stringResource(R.string.detail_views, drama.views),
                    color = Color(0xFFFFCA5A),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 16.sp,
                )
                if (drama.genres.isNotEmpty()) {
                    Spacer(Modifier.height(11.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        maxItemsInEachRow = 2,
                    ) {
                        drama.genres.forEach { genre ->
                            DetailChip(label = genre, modifier = Modifier.widthIn(min = 80.dp).heightIn(min = 22.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(17.dp))
        if (drama.description.isNotBlank()) {
            Text(
                text = drama.description,
                color = TextSecondary,
                fontSize = 13.sp,
                lineHeight = 16.77.sp,
            )
            Spacer(Modifier.height(38.dp))
        }
    }
}

@Composable
private fun DetailChip(label: String, modifier: Modifier, selected: Boolean = false) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) SunsetAction else SolidColor(SheetRowBg))
            .border(0.7.dp, if (selected) Color(0xFFE84827) else SunsetOutline, CircleShape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) TextPrimary else TextSecondary,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EpisodesSection(
    drama: Drama,
    maxUnlockedIndex: Int,
    currentEpisode: Int,
    onOpenPlayer: () -> Unit,
    onOpenEpisode: (Int) -> Unit,
    onRangeImpression: (IntRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (drama.episodes <= 0) return
    val rangeCount = (drama.episodes - 1) / RANGE_SIZE + 1
    val current = currentEpisode.coerceIn(1, drama.episodes)
    val currentRange = (current - 1) / RANGE_SIZE
    var selectedRange by remember(drama.id, current, rangeCount) { mutableIntStateOf(currentRange) }
    val shape = RoundedCornerShape(15.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .panelGradient(Color(0xFF2B2021), Color(0xFF211B1E), slope = 1.159f)
            .border(0.86.dp, Color(0xB3664842), shape)
            .padding(start = 11.dp, end = 11.dp, top = 9.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.episodes_title),
                color = TextPrimary,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.detail_episodes_total, drama.episodes),
                modifier = Modifier.weight(1f).wrapContentWidth(Alignment.End).noRippleClickable(onOpenPlayer),
                textAlign = TextAlign.End,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        val ranges = rememberLazyListState(initialFirstVisibleItemIndex = currentRange)
        LaunchedEffect(currentRange) { ranges.scrollToItem(currentRange) }
        LazyRow(state = ranges, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            items(rangeCount) { index ->
                val range = detailEpisodeRange(index, drama.episodes)
                DetailChip(
                    label = "${range.first}-${range.last}",
                    selected = selectedRange == index,
                    modifier = Modifier
                        .widthIn(min = if (index == 0) 76.dp else 86.dp)
                        .heightIn(min = 25.dp)
                        .semantics { selected = selectedRange == index }
                        .noRippleClickable { selectedRange = index },
                )
            }
        }

        val episodes = detailEpisodeRange(selectedRange, drama.episodes)
        // 沿用整段曝光口径，由页面按集去重，不依赖 LazyRow 的可见范围或预取。
        LaunchedEffect(drama.id, episodes) {
            onRangeImpression(episodes)
        }
        val first = episodes.first
        val targetIndex = if (selectedRange == currentRange) current - first else 0
        val cells = rememberLazyListState(initialFirstVisibleItemIndex = targetIndex)
        LaunchedEffect(first, targetIndex) { cells.scrollToItem(targetIndex) }

        // 整行用于横滑选集。375dp 画板下，每格约 49×30dp。
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 5.dp
            val cellWidth = ((maxWidth - gap * (PREVIEW_COUNT - 1)) / PREVIEW_COUNT).coerceAtLeast(38.dp)
            LazyRow(state = cells, horizontalArrangement = Arrangement.spacedBy(gap)) {
                items(episodes.last - first + 1, key = { first + it }) { offset ->
                    val ep = first + offset
                    Box(
                        modifier = Modifier
                            .size(cellWidth, 30.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (ep == current) SunsetAction else SolidColor(SheetRowBg))
                            .semantics { selected = ep == current }
                            .clickable(
                                enabled = ep <= maxUnlockedIndex,
                                interactionSource = null,
                                indication = null,
                            ) { onOpenEpisode(ep) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = ep.toString(),
                            color = TextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
