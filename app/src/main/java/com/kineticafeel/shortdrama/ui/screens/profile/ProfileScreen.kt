package com.kineticafeel.shortdrama.ui.screens.profile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.i18n.menuDisplayName
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.config.LocalMoneyEnabled
import com.kineticafeel.shortdrama.data.PlaybackRepository
import com.kineticafeel.shortdrama.ui.components.WalletBalanceSection
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.LocalSetAppLanguage
import com.kineticafeel.shortdrama.ui.components.LanguageBottomSheet
import com.kineticafeel.shortdrama.ui.navigation.DramaListKind
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.screens.withdraw.WithdrawDevToolsPanel
import com.kineticafeel.shortdrama.ui.screens.withdraw.rememberWithdrawController
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.SearchHint
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import kotlin.math.floor

private val ProfileBackground = Color(0xFF060606)
private val ProfileTopStart = Color(0xFF1B0E27)
private val ProfileTopMiddle = Color(0xFF312441)
private val ProfileTopEnd = Color(0xFF1F1A3A)
private val ProfileStatsSurface = Color(0x8F322E37)
private val ProfileMenuSurface = Color(0xFF130F1C)
private val ProfileMenuBorder = Color(0xFF212121)

/**
 * 「Profile」个人中心页 —— 复刻设计稿。
 *
 * 结构：标题 + 余额卡片（金钱相关，受 [LocalMoneyEnabled] 控制，首个版本默认隐藏）
 *      + 数据统计卡片（History / Favorites / Likes，点击进入对应列表页）
 *      + 菜单卡片（Language 弹语言选择框 / Feedback / Privacy）。
 */
@Composable
fun ProfileScreen() {
    val moneyEnabled = LocalMoneyEnabled.current
    val navigator = LocalAppNavigator.current
    val tabVisible = LocalTabVisible.current
    val language = LocalAppLanguage.current
    val setLanguage = LocalSetAppLanguage.current
    var showLanguageSheet by remember { mutableStateOf(false) }
    val devToolsEnabled = BuildConfig.SHOW_LOG
    val devToolsController = if (devToolsEnabled) rememberWithdrawController() else null
    var showDevTools by remember { mutableStateOf(false) }

    TrackReelPerksPage(ReelPerksAnalytics.Page.PROFILE, visible = tabVisible)

    Box(
        Modifier
            .fillMaxSize()
            .background(ProfileBackground),
    ) {
        // 顶部暖色渐隐背景（对齐设计稿的 bg）
        Box(
            Modifier
                .fillMaxWidth()
                .height(360.dp)
                .background(
                    Brush.linearGradient(listOf(ProfileTopStart, ProfileTopMiddle, ProfileTopEnd))
                ),
        ) {
            Image(
                painter = painterResource(com.kineticafeel.shortdrama.R.drawable.profile_bg_texture),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.06f },
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color.Transparent,
                                0.78f to ProfileBackground,
                                1f to ProfileBackground,
                            ),
                        )
                    )
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding(),
        ) {
            Text(
                text = stringResource(R.string.tab_profile),
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(
                    start = 16.dp,
                    top = if (moneyEnabled) 20.dp else 34.dp,
                    bottom = if (moneyEnabled) 35.dp else 30.dp,
                ),
            )

            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (moneyEnabled) 12.dp else 16.dp),
            ) {
                if (moneyEnabled) WalletBalanceSection("profile")
                StatsCard(onOpenList = navigator::openDramaList)
                MenuCard(
                    currentLanguage = language.menuDisplayName(),
                    onLanguageClick = { showLanguageSheet = true },
                    showDevTools = devToolsEnabled,
                    onDevToolsClick = { showDevTools = true },
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showLanguageSheet) {
        LanguageBottomSheet(
            current = language,
            onSelect = {
                if (it != language) {
                    ReelPerksAnalytics.languageChange(fromLang = language.tag, toLang = it.tag)
                }
                setLanguage(it)
                showLanguageSheet = false
            },
            onDismiss = { showLanguageSheet = false },
        )
    }

    if (devToolsEnabled && showDevTools && devToolsController != null) {
        WithdrawDevToolsPanel(
            controller = devToolsController,
            onDismiss = { showDevTools = false },
        )
    }
}

/* ----------------------------- 数据统计卡片 ----------------------------- */

@Composable
private fun StatsCard(
    onOpenList: (DramaListKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repo = remember { PlaybackRepository.create(context) }
    val history by repo.observeWatched().collectAsState(initial = null)
    val favorites by repo.observeFavorited().collectAsState(initial = null)
    val likes by repo.observeLiked().collectAsState(initial = null)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ProfileStatsSurface)
            .height(72.dp)
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatItem(
            value = history?.size,
            labelRes = R.string.profile_history,
            icon = R.drawable.profile_stat_history,
            modifier = Modifier.weight(1f),
            animationDelayMillis = 0,
        ) { onOpenList(DramaListKind.History) }
        StatDivider()
        StatItem(
            value = likes?.size,
            labelRes = R.string.profile_likes,
            icon = R.drawable.profile_stat_likes,
            modifier = Modifier.weight(1f),
            animationDelayMillis = 60,
        ) { onOpenList(DramaListKind.Likes) }
        StatDivider()
        StatItem(
            value = favorites?.size,
            labelRes = R.string.profile_saved,
            icon = R.drawable.profile_stat_saved,
            modifier = Modifier.weight(1f),
            animationDelayMillis = 120,
        ) { onOpenList(DramaListKind.Favorites) }
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(38.dp)
            .background(Color(0xFF514B58)),
    )
}

@Composable
private fun StatItem(
    value: Int?,
    labelRes: Int,
    icon: Int,
    modifier: Modifier = Modifier,
    animationDelayMillis: Int = 0,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier.clickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick,
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Image(painter = painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedStatNumber(value = value, delayMillis = animationDelayMillis)
            Text(text = stringResource(labelRes), color = TextSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun AnimatedStatNumber(
    value: Int?,
    delayMillis: Int,
) {
    val count = remember { Animatable(0f) }
    var hasAnimatedInitialValue by remember { mutableStateOf(false) }
    val target = value ?: 0

    LaunchedEffect(value) {
        if (value == null) return@LaunchedEffect
        if (!hasAnimatedInitialValue) {
            count.snapTo(0f)
            count.animateTo(
                targetValue = target.toFloat(),
                animationSpec = tween(
                    durationMillis = (260 + target.coerceAtMost(12) * 28).coerceIn(260, 560),
                    delayMillis = delayMillis,
                    easing = FastOutSlowInEasing,
                ),
            )
            hasAnimatedInitialValue = true
        } else {
            count.snapTo(target.toFloat())
        }
    }

    val raw = count.value.coerceIn(0f, target.toFloat())
    val current = floor(raw).toInt().coerceAtMost(target)
    val next = (current + 1).coerceAtMost(target)
    val fraction = raw - floor(raw)
    val lineHeight = 24.dp

    Box(
        modifier = Modifier
            .height(lineHeight)
            .widthIn(min = 24.dp)
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        StatNumberText(
            text = current.toString(),
            modifier = Modifier.offset(y = -(lineHeight * fraction)),
        )
        StatNumberText(
            text = next.toString(),
            modifier = Modifier.offset(y = lineHeight * (1f - fraction)),
        )
    }
}

@Composable
private fun StatNumberText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
}

/* ----------------------------- 菜单卡片 ----------------------------- */

@Composable
private fun MenuCard(
    currentLanguage: String,
    onLanguageClick: () -> Unit,
    showDevTools: Boolean,
    onDevToolsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ProfileMenuSurface)
            .border(1.dp, ProfileMenuBorder, RoundedCornerShape(12.dp))
            .height(if (showDevTools) 230.dp else 176.dp)
            .padding(horizontal = 16.dp, vertical = 20.dp),
    ) {
        // 136dp content box: three 24dp rows with 30dp between them, matching Figma exactly.
        Column(Modifier.fillMaxSize()) {
            MenuRow(
                icon = R.drawable.profile_language,
                labelRes = R.string.menu_language,
                trailingText = currentLanguage,
                onClick = onLanguageClick,
                modifier = Modifier.height(24.dp),
            )
            Spacer(Modifier.height(30.dp))
            MenuRow(
                icon = R.drawable.profile_feedback,
                labelRes = R.string.menu_feedback,
                onClick = { openFeedbackEmail(context) },
                modifier = Modifier.height(24.dp),
            )
            Spacer(Modifier.height(30.dp))
            MenuRow(
                icon = R.drawable.profile_privacy,
                labelRes = R.string.menu_privacy,
                onClick = { openPrivacyPolicy(context) },
                modifier = Modifier.height(24.dp),
            )
            if (showDevTools) {
                Spacer(Modifier.height(30.dp))
                MenuRow(
                    icon = R.drawable.ic_dev_tools,
                    labelRes = R.string.menu_dev_tools,
                    onClick = onDevToolsClick,
                    modifier = Modifier.height(24.dp),
                )
            }
        }
    }
}

@Composable
private fun MenuRow(
    icon: Int,
    labelRes: Int,
    trailingText: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .then(modifier)
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(24.dp),
            )
            Text(text = stringResource(labelRes), color = Color.White, fontSize = 16.sp)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (trailingText != null) {
                Text(text = trailingText, color = SearchHint, fontSize = 14.sp)
            }
            Icon(
                painter = painterResource(R.drawable.menu_chevron),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun openFeedbackEmail(context: Context) {
    val email = BuildConfig.FEEDBACK_EMAIL
    if (email.isBlank()) {
        Toast.makeText(context, R.string.feedback_unavailable, Toast.LENGTH_SHORT).show()
        return
    }

    val subject = "${BuildConfig.APP_NAME} Feedback"
    val mailtoUri = Uri.parse("mailto:${Uri.encode(email, "@._+-")}?subject=${Uri.encode(subject)}")
    val mailtoIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
        putExtra(Intent.EXTRA_SUBJECT, subject)
    }
    if (mailtoIntent.resolveActivity(context.packageManager) == null) {
        Toast.makeText(context, R.string.feedback_unavailable, Toast.LENGTH_SHORT).show()
        return
    }
    context.startActivitySafely(
        Intent.createChooser(mailtoIntent, context.getString(R.string.menu_feedback)),
        R.string.feedback_unavailable,
    )
}

private fun openPrivacyPolicy(context: Context) {
    val url = BuildConfig.PRIVACY_POLICY_URL
    if (url.isBlank()) {
        Toast.makeText(context, R.string.privacy_unavailable, Toast.LENGTH_SHORT).show()
        return
    }
    context.startActivitySafely(
        PrivacyPolicyActivity.createIntent(context, url),
        R.string.privacy_unavailable,
    )
}

private fun Context.startActivitySafely(intent: Intent, fallbackMessageRes: Int) {
    val launchIntent = Intent(intent)
    if (launchIntent.component == null && launchIntent.resolveActivity(packageManager) == null) {
        Toast.makeText(this, fallbackMessageRes, Toast.LENGTH_SHORT).show()
        return
    }
    if (findActivity() == null) {
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        startActivity(launchIntent)
    }.onFailure {
        Toast.makeText(this, fallbackMessageRes, Toast.LENGTH_SHORT).show()
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
