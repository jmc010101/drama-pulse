package com.kineticafeel.shortdrama.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.components.AppSwitch
import com.kineticafeel.shortdrama.ui.theme.PlayerProgressPurple
import com.kineticafeel.shortdrama.ui.theme.SheetBg
import com.kineticafeel.shortdrama.ui.theme.SheetRowBg
import com.kineticafeel.shortdrama.ui.theme.SheetRowSelectedBg
import com.kineticafeel.shortdrama.ui.theme.TextPrimary

/** 倍速展示文案，如 1.0f -> "1.0x"。 */
fun speedLabel(speed: Float): String {
    val s = if (speed % 1f == 0f) "${speed.toInt()}.0" else speed.toString().trimEnd('0').trimEnd('.')
    // 保证至少一位小数：2 -> 2.0；1.25 -> 1.25；0.5 -> 0.5
    val normalized = if (!s.contains('.')) "$s.0" else s
    return "${normalized}x"
}

/** 弹框标题栏（居中标题 + 右上角关闭）。 */
@Composable
private fun SheetHeader(
    title: String,
    closeContentDescription: String,
    onDismiss: () -> Unit,
    speedStyle: Boolean = false,
) {
    Box(Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.Center),
        )
        Icon(
            painter = painterResource(if (speedStyle) R.drawable.search_clear else R.drawable.ic_close),
            contentDescription = closeContentDescription,
            tint = if (speedStyle) Color.Unspecified else TextPrimary,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(if (speedStyle) 18.dp else 24.dp)
                .noRippleClickable(onClick = onDismiss),
        )
    }
}

/* --------------------------------- More --------------------------------- */

/** 播放页 More 面板，Figma 7067:1187。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreSheet(
    pipEnabled: Boolean,
    onPlaybackSpeed: () -> Unit,
    onCurrentQuality: () -> Unit,
    onTogglePip: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Resolve in the app's locale before the bottom sheet creates its own window.
    val title = stringResource(R.string.more_title)
    val playbackSpeedLabel = stringResource(R.string.more_playback_speed)
    val currentQualityLabel = stringResource(R.string.more_current_quality)
    val pipLabel = stringResource(R.string.more_pip)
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
                .padding(top = 26.dp, bottom = 24.dp),
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(35.dp))
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SheetRowBg)
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    MoreNavRow(R.drawable.ic_more_speed, playbackSpeedLabel, onPlaybackSpeed)
                    MoreNavRow(R.drawable.ic_more_quality, currentQualityLabel, onCurrentQuality)
                }
                MoreSwitchRow(
                    iconRes = R.drawable.ic_more_pip,
                    label = pipLabel,
                    checked = pipEnabled,
                    onClick = onTogglePip,
                )
            }
        }
    }
}

@Composable
private fun MoreSwitchRow(iconRes: Int, label: String, checked: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(SheetRowBg).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(painterResource(iconRes), null, tint = Color.Unspecified, modifier = Modifier.size(22.dp))
        Text(text = label, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
        AppSwitch(
            checked = checked,
            onCheckedChange = { onClick() },
            checkedTrackColor = PlayerProgressPurple,
        )
    }
}

@Composable
private fun MoreNavRow(iconRes: Int, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().noRippleClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(painterResource(iconRes), null, tint = Color.Unspecified, modifier = Modifier.size(22.dp))
        Text(text = label, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Icon(
            painter = painterResource(R.drawable.ic_more_chevron),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(18.dp),
        )
    }
}

/* ------------------------------- Quality -------------------------------- */

/**
 * 清晰度弹框（复刻设计稿 1119-207）：540P / 720P / 1080P。
 * 默认 720P，仅 UI 切换，不改变实际码率。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualitySheet(
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val title = stringResource(R.string.quality_title)
    val closeContentDescription = stringResource(R.string.cd_close)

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
            SheetHeader(title, closeContentDescription, onDismiss)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QualityOptions.forEach { q ->
                    QualityPill(
                        label = q,
                        selected = q == current,
                        onClick = { onSelect(q) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun QualityPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .height(56.dp)
            .clip(shape)
            .background(if (selected) SheetRowSelectedBg else SheetRowBg)
            .then(if (selected) Modifier.border(1.dp, PlayerProgressPurple, shape) else Modifier)
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) PlayerProgressPurple else Color.White,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

/* -------------------------------- Speed --------------------------------- */

/**
 * 播放速度弹框：2.0x 到 0.5x，默认 1.0x；选择即改变 ExoPlayer 倍速。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedSheet(
    current: Float,
    onSelect: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val title = stringResource(R.string.speed_title)
    val closeContentDescription = stringResource(R.string.cd_close)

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SheetHeader(title, closeContentDescription, onDismiss, speedStyle = true)
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                SpeedOptions.forEach { s ->
                    SpeedRow(
                        label = speedLabel(s),
                        selected = s == current,
                        onClick = { onSelect(s) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(55.dp)
            .clip(shape)
            .background(if (selected) PlayerProgressPurple.copy(alpha = 0.16f) else SheetRowBg)
            .then(if (selected) Modifier.border(1.dp, PlayerProgressPurple, shape) else Modifier)
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = if (selected) PlayerProgressPurple else Color.White,
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(PlayerProgressPurple),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}
