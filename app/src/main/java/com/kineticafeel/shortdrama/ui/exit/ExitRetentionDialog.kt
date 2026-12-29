package com.kineticafeel.shortdrama.ui.exit

import android.os.Build
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.PlayerProgressPurple
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple

private val SheetSurface = Color(0xFF111426)
private val SheetBorder = Color(0xFF3D356A)
private val SecondaryButtonBg = Color(0xFF303244)
private val PrimaryStart = PlayerProgressPurple
private val PrimaryEnd = ReelPerksRewardPurple
private val HighlightPurple = Color(0xFF9B8CFF)

@Composable
fun ExitRetentionDialog(
    prompt: ExitRetentionPrompt,
    onShow: () -> Unit,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onExitClick: () -> Unit,
    onPrimary: () -> Unit,
) {
    val sheetEnter = remember { Animatable(42f) }
    LaunchedEffect(prompt) {
        onShow()
        sheetEnter.snapTo(42f)
        sheetEnter.animateTo(0f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = true,
            dismissOnBackPress = false,
        ),
    ) {
        BackHandler(onBack = onBack)
        EnableDialogBlurBehind(radius = 24)
        LocalizedDialogContent {
            Box(
                modifier = Modifier
                    .fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.60f))
                        .noRippleClickable(onDismiss),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .graphicsLayer { translationY = sheetEnter.value.dp.toPx() }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent()
                                }
                            }
                        },
                ) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                            .background(SheetSurface)
                            .border(
                                width = 1.dp,
                                color = SheetBorder,
                                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                            )
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp)
                            .padding(top = 88.dp, bottom = 72.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = prompt.toMessageText(),
                            color = Color.White,
                            fontSize = 20.sp,
                            lineHeight = 24.sp,
                            textAlign = TextAlign.Center,
                            style = TextStyle(fontWeight = FontWeight.Normal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                        )
                        Spacer(Modifier.height(32.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(13.dp),
                        ) {
                            RetentionButton(
                                text = stringResource(prompt.secondaryButton.textRes()),
                                primary = false,
                                onClick = onExitClick,
                                modifier = Modifier.weight(1f),
                            )
                            RetentionButton(
                                text = stringResource(prompt.primaryButton.textRes()),
                                primary = true,
                                onClick = onPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    CryingPlayBadge(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = (-49).dp)
                            .size(width = 134.dp, height = 122.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalizedDialogContent(content: @Composable () -> Unit) {
    val appLanguage = LocalAppLanguage.current
    val baseContext = LocalContext.current
    val localizedContext = remember(baseContext, appLanguage) {
        baseContext.appLocalizedContext(appLanguage)
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedContext.resources.configuration,
        content = content,
    )
}

@Composable
private fun RetentionButton(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(
                if (primary) {
                    Brush.horizontalGradient(listOf(PrimaryStart, PrimaryEnd))
                } else {
                    Brush.horizontalGradient(listOf(SecondaryButtonBg, SecondaryButtonBg))
                }
            )
            .noRippleClickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 16.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun CryingPlayBadge(modifier: Modifier = Modifier) {
    val loop = rememberInfiniteTransition(label = "exitCryingBadge")
    // Gentle life for the whole badge (drags the baked-in artwork + decorations along).
    val bob by loop.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "badgeBob",
    )
    val wobble by loop.animateFloat(
        initialValue = -2.2f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "badgeWobble",
    )
    val breathe by loop.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "badgeBreathe",
    )

    Box(
        modifier = modifier.graphicsLayer {
            translationY = bob.dp.toPx()
            rotationZ = wobble
            scaleX = breathe
            scaleY = breathe
        },
    ) {
        Image(
            painter = painterResource(R.drawable.img_exit_retention_badge),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun ExitRetentionPrompt.toMessageText() = when (val msg = message) {
    is ExitRetentionMessage.WatchMoreToAmount -> highlightedText(
        text = stringResource(R.string.exit_retention_watch_more_amount, msg.episodes, msg.amountText),
        highlights = listOf(msg.episodes.toString(), msg.amountText),
    )
    is ExitRetentionMessage.OnlyEpisodesLeftToAmount -> highlightedText(
        text = stringResource(R.string.exit_retention_only_left_amount, msg.episodes, msg.amountText),
        highlights = listOf(msg.episodes.toString(), msg.amountText),
    )
    is ExitRetentionMessage.OnlyEpisodesLeftToThreshold -> highlightedText(
        text = stringResource(R.string.exit_retention_only_left_threshold, msg.episodes),
        highlights = listOf(msg.episodes.toString()),
    )
    ExitRetentionMessage.RequirementMet -> highlightedText(
        text = stringResource(R.string.exit_retention_requirement_met),
        highlights = emptyList(),
    )
    ExitRetentionMessage.CheckInMissing -> highlightedText(
        text = stringResource(R.string.exit_retention_check_in_missing, LocalCurrencyController.current.formatCompact(300.0)),
        highlights = listOf(LocalCurrencyController.current.formatCompact(300.0)),
    )
    ExitRetentionMessage.TreasureMissing -> highlightedText(
        text = stringResource(R.string.exit_retention_treasure_missing),
        highlights = emptyList(),
    )
    ExitRetentionMessage.MoreTasks -> highlightedText(
        text = stringResource(R.string.exit_retention_more_tasks, LocalCurrencyController.current.formatCompact(300.0)),
        highlights = listOf(LocalCurrencyController.current.formatCompact(300.0)),
    )
}

private fun highlightedText(text: String, highlights: List<String>) = buildAnnotatedString {
    var cursor = 0
    highlights
        .filter { it.isNotBlank() }
        .mapNotNull { token ->
            val start = text.indexOf(token, startIndex = cursor)
            if (start < 0) null else start to token
        }
        .sortedBy { it.first }
        .forEach { (start, token) ->
            if (start > cursor) append(text.substring(cursor, start))
            withStyle(SpanStyle(color = HighlightPurple, fontWeight = FontWeight.SemiBold)) {
                append(token)
            }
            cursor = start + token.length
        }
    if (cursor < text.length) append(text.substring(cursor))
}

@StringRes
private fun ExitRetentionSecondaryButton.textRes(): Int = when (this) {
    ExitRetentionSecondaryButton.ConfirmExit -> R.string.exit_retention_confirm_exit
    ExitRetentionSecondaryButton.Exit -> R.string.exit_retention_exit
}

@StringRes
private fun ExitRetentionPrimaryButton.textRes(): Int = when (this) {
    ExitRetentionPrimaryButton.WatchDrama -> R.string.exit_retention_watch_drama
    ExitRetentionPrimaryButton.GoToTask -> R.string.exit_retention_go_to_task
    ExitRetentionPrimaryButton.Claim -> R.string.treasure_claim
    ExitRetentionPrimaryButton.WithdrawNow -> R.string.withdraw_now
}

@Composable
private fun EnableDialogBlurBehind(radius: Int) {
    val view = LocalView.current
    DisposableEffect(view, radius) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = radius }
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = 0 }
            }
        }
    }
}
