package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.EpisodePlaybackProgress
import com.kineticafeel.shortdrama.ui.modifier.enterOnVisible

/**
 * 短剧 3 列网格。每张卡片首次滑入视口时错峰淡入上浮（[enterOnVisible]）。
 *
 * @param onOpen 点击某张卡片（进入播放详情页）。
 */
@Composable
fun DramaGrid(
    dramas: List<Drama>,
    modifier: Modifier = Modifier,
    onOpen: (Drama) -> Unit = {},
    onImpression: (Drama, Int) -> Unit = { _, _ -> },
    likesStyle: Boolean = false,
    progressEpisodes: Map<String, Int> = emptyMap(),
    playbackProgress: Map<String, EpisodePlaybackProgress> = emptyMap(),
    detailStyle: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (detailStyle) 8.dp else 14.dp),
    ) {
        val columns = if (likesStyle || playbackProgress.isNotEmpty()) 1 else 3
        dramas.chunked(columns).forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (detailStyle) 9.5.dp else 6.5.dp),
            ) {
                row.forEachIndexed { colIndex, drama ->
                    val position = rowIndex * columns + colIndex
                    LaunchedEffect(drama.id, position) {
                        onImpression(drama, position)
                    }
                    DramaCard(
                        drama = drama,
                        detailStyle = detailStyle,
                        likesStyle = likesStyle,
                        progressEpisode = progressEpisodes[drama.id],
                        playbackProgress = playbackProgress[drama.id],
                        onClick = { onOpen(drama) },
                        // 详情页已有整组入场动画，避免首屏底部的下一行一直透明。
                        modifier = Modifier.weight(1f).then(
                            if (detailStyle) Modifier else Modifier.enterOnVisible(colIndex = colIndex),
                        ),
                    )
                }
                // 补齐末行，保持卡片宽度一致
                repeat(columns - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
