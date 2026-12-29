package com.kineticafeel.shortdrama.ui.components

import android.os.Build
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.languageMenuOptions
import com.kineticafeel.shortdrama.i18n.menuCountryName
import com.kineticafeel.shortdrama.i18n.menuLanguageKey
import com.kineticafeel.shortdrama.ui.theme.SheetBg
import com.kineticafeel.shortdrama.ui.theme.SheetRowBg
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import java.util.Locale

private val LanguageRowHeight = 44.dp
private val LanguageRowSpacing = 5.dp

/**
 * 固定在底部的语言选择弹框：标题 + 右上角关闭 + 可滚动的语言列表。
 * 选中行使用暖色高亮和渐变单选标记。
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
            window.setDimAmount(0.53f)
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.Transparent.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = SheetBg.toArgb()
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
                color = SheetBg,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                border = BorderStroke(0.8.dp, Color(0xF2493D40)),
                shadowElevation = 12.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets(bottom = 38.dp)))
                        .padding(horizontal = 16.dp),
                ) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                        Box(
                            Modifier.align(Alignment.TopCenter)
                                .padding(top = 9.dp)
                                .size(53.dp, 4.dp)
                                .background(Color(0xFF99665A), CircleShape),
                        )
                        Text(
                            text = title,
                            color = TextPrimary,
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.Center)
                                .padding(start = 36.dp, end = 36.dp, top = 19.dp, bottom = 11.dp),
                        )
                        val closeInteraction = remember { MutableInteractionSource() }
                        Icon(
                            painter = painterResource(R.drawable.sunset_player_close),
                            contentDescription = closeContentDescription,
                            tint = Color.Unspecified,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(top = 7.dp)
                                .size(48.dp)
                                .clickable(
                                    interactionSource = closeInteraction,
                                    indication = null,
                                    onClick = onDismiss,
                                )
                                .padding(start = 17.5.dp, end = 8.5.dp, top = 13.dp, bottom = 13.dp),
                        )
                    }

                    // 设计稿首屏展示九行，较矮的窗口由列表滚动适配。
                    LazyColumn(
                        modifier = Modifier
                            .heightIn(max = LanguageRowHeight * 9 + LanguageRowSpacing * 8)
                            .selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(LanguageRowSpacing),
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
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = LanguageRowHeight)
            .clip(shape)
            .background(if (selected) Color(0xFF51281C) else SheetRowBg)
            .border(
                width = if (selected) 1.dp else 0.75.dp,
                color = if (selected) Color(0xF2FF793C) else SunsetOutline,
                shape = shape,
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(start = 13.dp, end = 11.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${language.languageName} ($countryName)",
            modifier = Modifier.weight(1f).padding(end = 12.dp, bottom = 3.dp),
            color = TextPrimary,
            fontSize = 15.sp,
            lineHeight = 18.45.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
        Image(
            painter = painterResource(
                if (selected) R.drawable.sunset_language_radio_on else R.drawable.sunset_language_radio,
            ),
            contentDescription = null,
            modifier = Modifier.size(22.dp),
        )
    }
}
