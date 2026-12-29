package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.EpisodePlaybackProgress
import com.kineticafeel.shortdrama.ui.theme.ScrimBlack50
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import com.kineticafeel.shortdrama.ui.theme.ReelPerksHotBadgeEnd
import com.kineticafeel.shortdrama.ui.theme.ReelPerksHotBadgeStart
import com.kineticafeel.shortdrama.ui.theme.ReelPerksNewBadge
import com.kineticafeel.shortdrama.ui.theme.ReelPerksTabActive

/**
 * 单个短剧卡片：封面 + 分类标签，下方两行标题与集数。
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
    onRemoveFavorite: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val showsProgress = playbackProgress != null
    val roundedCover = savedStyle || likesStyle || showsProgress
    Column(
        modifier = modifier.clickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = if (showsProgress) Modifier.clip(RoundedCornerShape(12.dp)) else Modifier) {
            DramaCover(
                url = drama.cover,
                contentDescription = drama.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (roundedCover) 110f / 150f else 116f / 150f)
                    .clip(RoundedCornerShape(if (roundedCover) 12.dp else 6.dp)),
            )
            if (playbackProgress != null) {
                val totalEpisodes = drama.episodes.coerceAtLeast(0)
                val watchedEpisode = if (totalEpisodes > 0) {
                    (progressEpisode ?: 1).coerceIn(1, totalEpisodes)
                } else 0
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(41.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.35f to Color.Black.copy(alpha = 0.8f),
                                1f to Color.Black.copy(alpha = 0.8f),
                            ),
                        )
                        .padding(start = 6.dp, end = 6.dp, top = 8.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.likes_play),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.history_episode_progress, watchedEpisode, totalEpisodes),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                        val fraction = playbackProgress.fraction
                        Box(
                            Modifier.fillMaxWidth().height(3.dp).progressSemantics(fraction)
                                .clip(RoundedCornerShape(100)).background(Color(0xFF76767C)),
                        ) {
                            Box(
                                Modifier.fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .background(ReelPerksTabActive),
                            )
                        }
                    }
                }
            }
            // 分类标签（后端暂无 tag，空则不展示）
            val normalizedTag = drama.tag.trim().lowercase()
            val badgeText = when (normalizedTag) {
                "hot" -> "Hot"
                "new" -> "New"
                else -> drama.tag.trim()
            }
            if (savedStyle && badgeText.isNotBlank()) {
                Text(
                    text = badgeText,
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 6.dp, bottom = 10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(ScrimBlack50)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            } else if (!showsProgress && badgeText.isNotBlank()) {
                val isHot = badgeText.equals("hot", ignoreCase = true)
                val isNew = badgeText.equals("new", ignoreCase = true)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .height(16.dp)
                        .clip(
                            RoundedCornerShape(
                                topEnd = 12.dp,
                                bottomEnd = 0.dp,
                                bottomStart = 6.dp,
                                topStart = 0.dp,
                            ),
                        )
                        .background(
                            if (isHot) {
                                Brush.horizontalGradient(
                                    listOf(ReelPerksHotBadgeStart, ReelPerksHotBadgeEnd),
                                )
                            } else {
                                Brush.horizontalGradient(
                                    listOf(ScrimBlack50, ScrimBlack50),
                                )
                            },
                        )
                        .then(
                            if (isNew) {
                                Modifier.background(ReelPerksNewBadge)
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.graphicsLayer { rotationZ = -12f },
                    )
                }
            }
            if (savedStyle) {
                Box(
                    modifier = Modifier.align(Alignment.TopEnd)
                        .then(
                            if (onRemoveFavorite != null) {
                                Modifier.size(48.dp).clickable(role = Role.Button, onClick = onRemoveFavorite)
                            } else Modifier,
                        ),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_saved_bookmark),
                        contentDescription = stringResource(
                            if (onRemoveFavorite != null) R.string.saved_remove else R.string.cd_favorite,
                        ),
                        modifier = Modifier.padding(6.dp).size(24.dp),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = drama.title,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 18.sp,
                minLines = if (likesStyle) 2 else 1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!showsProgress) Text(
                text = stringResource(R.string.drama_episodes, drama.episodes),
                color = TextSecondary,
                fontSize = 12.sp,
            )
        }
    }
}
