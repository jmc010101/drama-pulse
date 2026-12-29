package com.kineticafeel.shortdrama.ui.components

import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.languageMenuOptions
import com.kineticafeel.shortdrama.i18n.menuLanguageKey
import com.kineticafeel.shortdrama.i18n.menuCountryName
import com.kineticafeel.shortdrama.config.AppMarket
import java.util.Locale
import com.kineticafeel.shortdrama.ui.theme.PlayerControlPurple
import com.kineticafeel.shortdrama.ui.theme.SheetRowBg
import com.kineticafeel.shortdrama.ui.theme.TextPrimary

private val LanguageSheetBackground = Color(0xFF130F1C)

/**
 * 固定在底部的语言选择弹框：标题 + 右上角关闭 + 可滚动的语言列表。
 * 选中行为紫框紫字 + 紫色对勾，其余为深灰行，与个人页紫色主题一致。
 * 点击外部空白、系统返回或关闭按钮时关闭；选中语言由调用方关闭，滑动不会关闭。
 *
 * @param current  当前选中的语言
 * @param onSelect 选择某语言
 * @param onDismiss 关闭弹框
 */
@Composable
fun LanguageBottomSheet(
    current: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val title = stringResource(R.string.menu_language)
    val closeContentDescription = stringResource(R.string.cd_close)
    val deviceLocale = Locale.getDefault()
    val options = remember(deviceLocale, current) {
        languageMenuOptions(deviceLocale).sortedBy { it.menuLanguageKey != current.menuLanguageKey }
    }
    fun isSelected(option: AppLanguage) = option.menuLanguageKey == current.menuLanguageKey &&
        AppMarket.resolve(deviceLocale, option) == AppMarket.current(current)
    val listState = rememberLazyListState()
    // A fixed dialog keeps list drags and flings independent of dismissal.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = true,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        SideEffect {
            // Compose 1.7 measures non-default-width dialogs using screenHeightDp,
            // which can exceed the actual window after system bars are excluded.
            // Use the window's real measure constraints with an explicitly full-size window.
            window.setLayout(MATCH_PARENT, MATCH_PARENT)
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.Transparent.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = LanguageSheetBackground.toArgb()
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .statusBarsPadding(),
                color = LanguageSheetBackground,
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
                    // 标题 + 关闭
                    Box(Modifier.fillMaxWidth()) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        val closeInteraction = remember { MutableInteractionSource() }
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = closeContentDescription,
                            tint = TextPrimary,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(24.dp)
                                .clickable(
                                    interactionSource = closeInteraction,
                                    indication = null,
                                    onClick = onDismiss,
                                ),
                        )
                    }

                    // 语言行
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.heightIn(max = 480.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(options, key = { it.tag }) { lang ->
                            LanguageRow(
                                language = lang,
                                selected = isSelected(lang),
                                countryName = lang.menuCountryName(deviceLocale),
                                onClick = { onSelect(lang) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageRow(
    language: AppLanguage,
    countryName: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 55.dp)
            .clip(shape)
            .background(if (selected) PlayerControlPurple.copy(alpha = 0.16f) else SheetRowBg)
            .then(if (selected) Modifier.border(1.dp, PlayerControlPurple, shape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "${language.languageName} ($countryName)",
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            color = if (selected) PlayerControlPurple else TextPrimary,
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(PlayerControlPurple),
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
