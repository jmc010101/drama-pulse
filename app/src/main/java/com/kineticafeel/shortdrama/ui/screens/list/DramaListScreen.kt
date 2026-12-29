package com.kineticafeel.shortdrama.ui.screens.list

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.collectAsState
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.data.DramaTextCatalog
import com.kineticafeel.shortdrama.data.EngagementRepository
import com.kineticafeel.shortdrama.data.EpisodePlaybackProgress
import com.kineticafeel.shortdrama.data.PlaybackRepository
import com.kineticafeel.shortdrama.data.db.PendingFavoriteRemoval
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.DramaGrid
import com.kineticafeel.shortdrama.ui.navigation.DramaListKind
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import kotlinx.coroutines.flow.flowOf

/**
 * 短剧列表详情页（个人页 History / Saved / Likes 点击进入）：
 * 返回顶栏 + 居中标题 + 复用首页的三列网格。
 *
 * 数据来自 Room：按 [kind] 读取看过 / 收藏 / 点赞过的剧（最近优先），点击进入播放页。
 *
 * @param kind   列表类型（决定标题与数据源）
 * @param onBack 返回回调
 */
@Composable
fun DramaListScreen(
    kind: DramaListKind,
    onBack: () -> Unit,
) {
    val isSaved = kind == DramaListKind.Favorites
    val isLikes = kind == DramaListKind.Likes
    val context = LocalContext.current
    val appLanguageTag = LocalAppLanguage.current.tag
    val navigator = LocalAppNavigator.current
    val repo = remember { PlaybackRepository.create(context) }
    val textCatalog = remember(context) { DramaTextCatalog.get(context) }
    val catalog = remember(context) { DramaRepository.get(context) }
    val engagement = remember(context, isSaved) { if (isSaved) EngagementRepository.get(context) else null }
    val impressedContent = remember { mutableSetOf<String>() }
    val listKind = when (kind) {
        DramaListKind.History -> ReelPerksAnalytics.ListKind.HISTORY
        DramaListKind.Favorites -> ReelPerksAnalytics.ListKind.FAVORITES
        DramaListKind.Likes -> ReelPerksAnalytics.ListKind.LIKES
    }

    TrackReelPerksPage(
        pageName = ReelPerksAnalytics.Page.DRAMA_LIST,
        listKind = listKind,
    )

    val history by remember(repo, kind) {
        if (kind == DramaListKind.History) repo.observeWatchedWithProgress() else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val savedSnapshot by remember(repo, isSaved) {
        if (isSaved) repo.observeSavedWithPendingRemovals() else flowOf(emptyList())
    }.collectAsState(initial = null)
    val saved = savedSnapshot.orEmpty()
    val likes by remember(repo, isLikes) {
        if (isLikes) repo.observeLiked() else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val states = remember(kind, history, saved, likes) {
        when (kind) {
            DramaListKind.History -> history.map { it.drama }
            DramaListKind.Favorites -> saved.map { it.drama }
            DramaListKind.Likes -> likes
        }
    }
    val pendingRemovals = remember(saved) {
        saved.mapNotNull { entry ->
            val drama = entry.drama
            entry.removalDeadline?.let { PendingFavoriteRemoval(drama.dramaId, drama.title, drama.cover, drama.totalEpisodes, it) }
        }.sortedWith(compareBy({ it.deadline }, { it.dramaId }))
    }
    val pendingIds = remember(pendingRemovals) { pendingRemovals.mapTo(mutableSetOf()) { it.dramaId } }
    val playbackProgress = remember(history) {
        history.associate { it.drama.dramaId to EpisodePlaybackProgress(it.positionMs, it.durationMs) }
    }
    val progressEpisodes = remember(history) { history.associate { it.drama.dramaId to it.drama.lastEpisodeIndex } }
    // 把 Room 行（含展示快照）映射回 Drama（保持 Room 的倒序）
    val dramas = remember(states, appLanguageTag, textCatalog) {
        states.map {
            val drama = Drama(
                id = it.dramaId,
                title = it.title,
                episodes = it.totalEpisodes,
                cover = it.cover,
                description = "",
                tag = catalog.cachedDrama(it.dramaId, appLanguageTag)?.tag.orEmpty(),
            )
            textCatalog.localize(drama, appLanguageTag)
        }
    }
    val isEmpty = dramas.isEmpty()
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val onOpen: (Drama) -> Unit = { drama ->
        val position = dramas.indexOfFirst { it.id == drama.id }.coerceAtLeast(0)
        ReelPerksAnalytics.contentClick(
            dramaId = drama.id,
            contentType = ReelPerksAnalytics.ContentType.HISTORY_ITEM,
            sourcePage = ReelPerksAnalytics.Page.DRAMA_LIST,
            position = position,
        )
        navigator.openPlayer(dramaId = drama.id, source = ReelPerksAnalytics.PlaySource.CARD)
    }
    val onImpression: (Drama, Int) -> Unit = { drama, position ->
        if (impressedContent.add("${drama.id}:$position")) {
            ReelPerksAnalytics.contentImpression(
                dramaId = drama.id,
                contentType = ReelPerksAnalytics.ContentType.HISTORY_ITEM,
                sourcePage = ReelPerksAnalytics.Page.DRAMA_LIST,
                position = position,
            )
        }
    }
    val emptyContent: @Composable () -> Unit = {
        EmptyDramaList(Modifier.offset(y = -60.dp - 22.dp - statusBarHeight / 2))
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF060606))
                .statusBarsPadding(),
        ) {
            // 顶栏：返回箭头（左）+ 居中标题
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp),
            ) {
                val interaction = remember { MutableInteractionSource() }
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.cd_back),
                    tint = TextPrimary,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                        .size(40.dp)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = onBack,
                        )
                        .padding(8.dp),
                )
                Text(
                    text = stringResource(
                        if (isSaved) R.string.profile_saved else kind.titleRes,
                    ),
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            if (engagement != null) {
                if (savedSnapshot != null) {
                    SavedDramaGrid(
                        dramas = dramas,
                        pendingIds = pendingIds,
                        onRemove = { engagement.launchQueueFavoriteRemoval(it) },
                        onOpen = onOpen,
                        onImpression = onImpression,
                        emptyContent = emptyContent,
                    )
                }
            } else if (isEmpty) {
                emptyContent()
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Spacer(Modifier.height(16.dp))
                    DramaGrid(
                        dramas = dramas,
                        likesStyle = isLikes,
                        progressEpisodes = progressEpisodes,
                        playbackProgress = playbackProgress,
                        onOpen = onOpen,
                        onImpression = onImpression,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
        if (engagement != null) {
            SavedUndoNotice(
                pending = pendingRemovals,
                onUndo = { engagement.launchUndoFavoriteRemoval(it) },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun EmptyDramaList(contentModifier: Modifier) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Figma 7067:2074 positions the group relative to the full screen, above its center.
        Column(
            modifier = contentModifier.padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.drawable.profile_empty_video),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(160.dp).alpha(0.6f),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.search_empty),
                color = TextSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}
