package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.EpisodePlaybackProgress
import com.kineticafeel.shortdrama.ui.theme.HotBadgeEnd
import com.kineticafeel.shortdrama.ui.theme.HotBadgeStart
import com.kineticafeel.shortdrama.ui.theme.NewBadge
import com.kineticafeel.shortdrama.ui.theme.RewardSurface
import com.kineticafeel.shortdrama.ui.theme.ScrimBlack50
import com.kineticafeel.shortdrama.ui.theme.SunsetAccent
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import com.kineticafeel.shortdrama.ui.theme.SunsetSecondary
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary

private enum class PosterLayout(
    val aspectRatio: Float,
    val gap: Dp,
    val titleSize: TextUnit,
    val titleLineHeight: TextUnit,
    val episodeSize: TextUnit,
    val episodeLineHeight: TextUnit,
) {
    Default(108f / 141f, 6.dp, 13.sp, 15.sp, 12.sp, TextUnit.Unspecified),
    Search(3f / 4f, 8.dp, 14.sp, 18.sp, 12.sp, 15.sp),
    Detail(108f / 125f, 7.dp, 12.sp, 13.44.sp, 10.5.sp, 13.sp),
}

/**
 * 单个短剧卡片：封面 + 分类标签，下方标题与集数。
 *
 * @param onClick 点击卡片（进入播放详情页）。
 */
@Composable
fun DramaCard(
    drama: Drama,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    savedStyle: Boolean = false,
    likesStyle: Boolean = false,
    progressEpisode: Int? = null,
    playbackProgress: EpisodePlaybackProgress? = null,
    searchQuery: String? = null,
    onRemoveFavorite: (() -> Unit)? = null,
    detailStyle: Boolean = false,
) {
    if (savedStyle || likesStyle || playbackProgress != null) {
        LibraryRow(drama, progressEpisode, playbackProgress, onClick, onRemoveFavorite, modifier)
        return
    }
    val isSearchResult = searchQuery != null
    val layout = when {
        detailStyle -> PosterLayout.Detail
        isSearchResult -> PosterLayout.Search
        else -> PosterLayout.Default
    }
    Column(
        modifier = modifier.clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(layout.gap),
    ) {
        Box {
            DramaCover(
                url = drama.cover,
                contentDescription = drama.title,
                modifier = Modifier.fillMaxWidth()
                    .aspectRatio(layout.aspectRatio)
                    .clip(RoundedCornerShape(10.dp)),
            )
            // 分类标签（后端暂无 tag，空则不展示）
            val normalizedTag = drama.tag.trim().lowercase()
            val badgeText = when (normalizedTag) {
                "hot" -> "Hot"
                "new" -> "New"
                else -> drama.tag.trim()
            }
            if (badgeText.isNotBlank()) {
                val isHot = badgeText.equals("hot", ignoreCase = true)
                val isNew = badgeText.equals("new", ignoreCase = true)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .height(if (detailStyle) 20.dp else 21.dp)
                        .widthIn(min = if (detailStyle) 46.dp else 0.dp)
                        .clip(
                            if (detailStyle) RoundedCornerShape(9.dp) else RoundedCornerShape(
                                topEnd = 10.dp,
                                bottomEnd = 0.dp,
                                bottomStart = 8.dp,
                                topStart = 0.dp,
                            ),
                        )
                        .background(
                            when {
                                isNew -> NewBadge
                                isHot && detailStyle -> SunsetAction
                                isHot -> Brush.horizontalGradient(listOf(HotBadgeStart, HotBadgeEnd))
                                else -> Brush.horizontalGradient(listOf(ScrimBlack50, ScrimBlack50))
                            },
                        )
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeText,
                        color = if (detailStyle) TextPrimary else Color.White,
                        fontSize = if (detailStyle) 10.5.sp else 12.sp,
                        fontWeight = if (detailStyle) FontWeight.Bold else FontWeight.Medium,
                        fontStyle = if (detailStyle) FontStyle.Normal else FontStyle.Italic,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(if (detailStyle) 3.dp else 2.dp)) {
            Text(
                text = remember(drama.title, searchQuery) {
                    if (searchQuery == null) AnnotatedString(drama.title)
                    else highlightedDramaTitle(drama.title, searchQuery)
                },
                color = TextPrimary,
                fontSize = layout.titleSize,
                fontWeight = if (isSearchResult) FontWeight.SemiBold else FontWeight.Medium,
                lineHeight = layout.titleLineHeight,
                minLines = if (isSearchResult) 1 else 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.drama_episodes, drama.episodes),
                color = TextSecondary,
                fontSize = layout.episodeSize,
                lineHeight = layout.episodeLineHeight,
            )
        }
    }
}

internal fun highlightedDramaTitle(title: String, query: String): AnnotatedString = buildAnnotatedString {
    append(title)
    if (query.isBlank()) return@buildAnnotatedString

    val highlight = SpanStyle(color = SunsetAccent)
    var start = title.indexOf(query, ignoreCase = true)
    while (start >= 0) {
        val end = start + query.length
        addStyle(highlight, start, end)
        start = title.indexOf(query, startIndex = end, ignoreCase = true)
    }
}

@Composable
private fun LibraryRow(
    drama: Drama,
    episode: Int?,
    progress: EpisodePlaybackProgress?,
    onOpen: () -> Unit,
    onRemove: (() -> Unit)?,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(RewardSurface).border(1.dp, SunsetOutline, shape)
            .clickable(onClick = onOpen).padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DramaCover(drama.cover, null, Modifier.size(59.dp, 79.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(drama.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (drama.tag.isNotBlank()) {
                Text(drama.tag, color = Color.White, fontSize = 11.sp, maxLines = 1,
                    modifier = Modifier.background(SunsetAction, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp))
            }
            val total = drama.episodes.coerceAtLeast(0)
            Text(
                if (progress == null) stringResource(R.string.drama_episodes, total)
                else stringResource(R.string.history_episode_progress, if (total > 0) (episode ?: 1).coerceIn(1, total) else 0, total),
                color = TextSecondary, fontSize = 12.sp,
            )
            if (progress != null) {
                Box(Modifier.fillMaxWidth().height(3.dp).progressSemantics(progress.fraction)
                    .clip(CircleShape).background(SunsetOutline)) {
                    Box(Modifier.fillMaxWidth(progress.fraction).fillMaxHeight().background(SunsetAction))
                }
            }
        }
        if (onRemove != null) {
            Image(painterResource(R.drawable.ic_player_favorite_selected), stringResource(R.string.saved_remove),
                Modifier.size(48.dp).clickable(role = Role.Button, onClick = onRemove).padding(13.dp))
        }
        Icon(painterResource(R.drawable.sunset_play), null, tint = SunsetAccent,
            modifier = Modifier.size(34.dp).background(SunsetSecondary, CircleShape).padding(11.dp))
    }
}
