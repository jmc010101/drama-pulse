package com.kineticafeel.shortdrama.ui.screens.player

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.components.NowPlayingEqualizer
import com.kineticafeel.shortdrama.ui.components.formatEpisodeNumber
import com.kineticafeel.shortdrama.ui.components.formatEpisodeRange
import com.kineticafeel.shortdrama.ui.theme.EpisodeLockedText
import com.kineticafeel.shortdrama.ui.theme.SheetBg
import com.kineticafeel.shortdrama.ui.theme.SheetRangeInactive
import com.kineticafeel.shortdrama.ui.theme.SheetRowBg
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import com.kineticafeel.shortdrama.ui.theme.TextPrimary

private const val RANGE_SIZE = 30

/**
 * 剧集弹框（复刻设计稿 1119-244）：分段（1-30 / 31-60…）+ 5 列集数网格。
 *
 * 规则：
 *  - 正在播放的那一集：红框红字 + 右下角动态「正在播放」均衡器。
 *  - 门控：只能点已解锁集（index ≤ maxUnlockedIndex）；当前集播完后才开放下一集。
 *    与播放页手动选集边界一致。
 *  - 换段（如 31-32 ↔ 1-30）行数不同导致高度变化，用 animateContentSize 平滑过渡。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodesSheet(
    totalEpisodes: Int,
    currentIndex: Int,
    maxUnlockedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val title = stringResource(R.string.episodes_title)
    val closeContentDescription = stringResource(R.string.cd_close)
    val rangeCount = (totalEpisodes + RANGE_SIZE - 1) / RANGE_SIZE
    var selectedRange by remember { mutableIntStateOf((currentIndex - 1) / RANGE_SIZE) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SheetBg,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // 标题 + 关闭
            Box(Modifier.fillMaxWidth()) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = closeContentDescription,
                    tint = TextPrimary,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(24.dp)
                        .noRippleClickable(onClick = onDismiss),
                )
            }

            // 分段（1-30 | 31-60 …）
            if (rangeCount > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    (0 until rangeCount).forEach { r ->
                        val start = r * RANGE_SIZE + 1
                        val end = minOf((r + 1) * RANGE_SIZE, totalEpisodes)
                        val selected = r == selectedRange
                        Text(
                            text = formatEpisodeRange(start, end),
                            color = if (selected) Color.White else SheetRangeInactive,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            modifier = Modifier.clip(CircleShape)
                                .background(if (selected) SunsetAction else SolidColor(SheetRowBg))
                                .noRippleClickable { selectedRange = r }.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            // 集数网格（5 列）。换段时高度平滑过渡。
            val from = selectedRange * RANGE_SIZE + 1
            val to = minOf((selectedRange + 1) * RANGE_SIZE, totalEpisodes)
            val episodes = (from..to).toList()
            Column(
                modifier = Modifier.animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                episodes.chunked(5).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        rowItems.forEach { ep ->
                            EpisodeCell(
                                number = ep,
                                isCurrent = ep == currentIndex,
                                locked = ep > maxUnlockedIndex,
                                onClick = { onSelect(ep) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        // 补齐不足 5 个的行，保持列宽一致
                        repeat(5 - rowItems.size) { Box(Modifier.weight(1f)) }
                    }
                }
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
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(shape)
            .background(if (isCurrent) SunsetAction else SolidColor(SheetRowBg))
            .border(1.dp, SunsetOutline, shape)
            .then(if (locked) Modifier else Modifier.noRippleClickable(onClick = onClick)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = formatEpisodeNumber(number),
            color = when {
                isCurrent -> Color.White
                locked -> EpisodeLockedText
                else -> Color.White
            },
            fontSize = 16.sp,
            fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
        )
        if (isCurrent) {
            NowPlayingEqualizer(
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 7.dp, bottom = 7.dp),
            )
        }
    }
}
