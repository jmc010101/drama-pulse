package com.kineticafeel.shortdrama.ui.screens.player

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.theme.CardSurface
import com.kineticafeel.shortdrama.ui.theme.PlayerProgress
import com.kineticafeel.shortdrama.ui.theme.SheetBg
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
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
            painter = painterResource(R.drawable.ic_close),
            contentDescription = closeContentDescription,
            tint = TextPrimary,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(24.dp)
                .noRippleClickable(onClick = onDismiss),
        )
    }
}

private val MenuRowShape = RoundedCornerShape(13.dp)
private val MenuRowBrush = Brush.linearGradient(listOf(Color(0xFF2B2021), Color(0xFF211B1E)))
private val MenuIconBrush = Brush.linearGradient(listOf(Color(0xFF63301F), Color(0xFF39201E)))

@Composable
internal fun Modifier.mirrorPlayerArrow(): Modifier =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) scale(-1f, 1f) else this

private fun Modifier.menuRow() = fillMaxWidth()
    .clip(MenuRowShape)
    .background(MenuRowBrush)
    .border(0.86.dp, Color(0xB3664842), MenuRowShape)

/** More 和倍速面板的标题、关闭按钮及可滚动选项区域。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerMenuSheet(
    title: String,
    onDismiss: () -> Unit,
    isMore: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val closeLabel = stringResource(R.string.cd_close)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetBg,
        scrimColor = Color(0x87000000),
        shape = shape,
        dragHandle = null,
    ) {
        // 弹窗使用独立窗口，浅色系统主题下也要延续菜单的深色背景。
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) {
            if (window == null) return@LaunchedEffect
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            @Suppress("DEPRECATION")
            window.navigationBarColor = SheetBg.toArgb()
        }
        Column(
            modifier = Modifier.fillMaxWidth()
                .border(0.8.dp, Color(0xF2493D40), shape)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Box(Modifier.fillMaxWidth().height(if (isMore) 88.dp else 66.dp)) {
                Box(
                    Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                        .size(53.dp, 4.dp).background(Color(0xFF99665A), CircleShape),
                )
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.TopCenter)
                        .padding(top = 19.dp, start = 40.dp, end = 40.dp)
                        .height(38.dp).wrapContentHeight(),
                )
                Icon(
                    painter = painterResource(R.drawable.sunset_player_close),
                    contentDescription = closeLabel,
                    tint = Color.Unspecified,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = if (isMore) 7.dp else 17.dp)
                        .size(44.dp).noRippleClickable(onClick = onDismiss)
                        .padding(start = 14.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                )
            }
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
                    .padding(bottom = if (isMore) 13.dp else 4.dp)
                    .then(if (isMore) Modifier else Modifier.selectableGroup()),
                verticalArrangement = Arrangement.spacedBy(if (isMore) 6.dp else 8.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
fun MoreSheet(
    pipEnabled: Boolean,
    onPlaybackSpeed: () -> Unit,
    onCurrentQuality: () -> Unit,
    onTogglePip: () -> Unit,
    onDismiss: () -> Unit,
) {
    val playbackSpeedLabel = stringResource(R.string.more_playback_speed)
    val currentQualityLabel = stringResource(R.string.more_current_quality)
    val pipLabel = stringResource(R.string.more_pip)
    PlayerMenuSheet(stringResource(R.string.more_title), onDismiss, isMore = true) {
        MoreRow(R.drawable.sunset_speed, playbackSpeedLabel, onPlaybackSpeed)
        MoreRow(R.drawable.sunset_quality, currentQualityLabel, onCurrentQuality)
        MoreRow(R.drawable.sunset_pip, pipLabel, onTogglePip, checked = pipEnabled)
    }
}

@Composable
private fun MoreRow(iconRes: Int, label: String, onClick: () -> Unit, checked: Boolean? = null) {
    val action = if (checked == null) Modifier.noRippleClickable(onClick)
        else Modifier.toggleable(value = checked, role = Role.Switch) { onClick() }
    Row(
        modifier = Modifier.menuRow().heightIn(min = 51.dp).then(action)
            .padding(start = 9.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(35.dp).background(MenuIconBrush, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(iconRes), null, Modifier.size(22.dp))
        }
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 14.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        if (checked == null) {
            Image(painterResource(R.drawable.sunset_player_arrow), null, Modifier.size(22.dp).mirrorPlayerArrow())
        } else {
            Box(
                Modifier.size(39.dp, 23.dp)
                    .background(if (checked) PlayerProgress else Color(0xFF513735), CircleShape)
                    .padding(3.dp),
                contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Image(painterResource(R.drawable.sunset_player_switch), null, Modifier.size(17.dp))
            }
        }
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QualityOptions.forEach { q ->
                    PlayerOption(label = q, selected = q == current, onClick = { onSelect(q) })
                }
            }
        }
    }
}

/* -------------------------------- Speed --------------------------------- */

/**
 * 播放速度弹框：2.0x 到 0.5x，默认 1.0x；选择即改变 ExoPlayer 倍速。
 */
@Composable
fun SpeedSheet(
    current: Float,
    onSelect: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    PlayerMenuSheet(stringResource(R.string.speed_title), onDismiss) {
        SpeedOptions.forEach { speed ->
            val selected = speed == current
            Row(
                modifier = Modifier.menuRow().heightIn(min = 49.dp)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(speed) })
                    .padding(start = 17.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = speedLabel(speed),
                    color = TextPrimary,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
                Image(
                    painterResource(if (selected) R.drawable.sunset_player_radio_on else R.drawable.sunset_player_radio),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun PlayerOption(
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
            .background(CardSurface).border(1.dp, SunsetOutline, shape)
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
        Box(Modifier.size(20.dp).border(1.dp, if (selected) PlayerProgress else SunsetOutline, CircleShape),
            contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(11.dp).background(SunsetAction, CircleShape))
        }
    }
}
