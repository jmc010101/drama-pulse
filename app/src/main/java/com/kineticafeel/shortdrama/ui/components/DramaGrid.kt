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
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        dramas.chunked(3).forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.5.dp),
            ) {
                row.forEachIndexed { colIndex, drama ->
                    val position = rowIndex * 3 + colIndex
                    LaunchedEffect(drama.id, position) {
                        onImpression(drama, position)
                    }
                    DramaCard(
                        drama = drama,
                        likesStyle = likesStyle,
                        progressEpisode = progressEpisodes[drama.id],
                        playbackProgress = playbackProgress[drama.id],
                        onClick = { onOpen(drama) },
                        modifier = Modifier
                            .weight(1f)
                            .enterOnVisible(colIndex = colIndex),
                    )
                }
                // 补齐不足 3 个的行，保持卡片宽度一致
                repeat(3 - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
