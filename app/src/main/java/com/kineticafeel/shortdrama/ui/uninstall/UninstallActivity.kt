package com.kineticafeel.shortdrama.ui.uninstall

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import com.kineticafeel.shortdrama.MainActivity
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ShortDramaApp
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.showEpisodeAd
import com.kineticafeel.shortdrama.ad.showRewarded
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.PlayerAutoClaimPopupMode
import com.kineticafeel.shortdrama.config.PlayerAutoClaimPopupOnlineConfig
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.i18n.AppLocaleProvider
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.launcher.LauncherShortcuts
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.CoinGold
import com.kineticafeel.shortdrama.ui.theme.RewardSurface
import com.kineticafeel.shortdrama.ui.theme.ShortDramaTheme
import com.kineticafeel.shortdrama.ui.theme.SunsetAccent
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetMuted
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val AccentOrange = SunsetAccent
private val MutedText = SunsetMuted
private val CardBackground = BackgroundBlack
private val AccentBrush = SunsetAction

class UninstallActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (redirectLegacyLauncherIntent(intent)) return
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.BLACK
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            AppLocaleProvider {
                ShortDramaTheme {
                    UninstallRoute(
                        activity = this,
                        onHome = ::openHome,
                        onPlayback = { dramaId, episode -> openPlayback(dramaId, episode) },
                        onAppInfo = ::openAppInfo,
                        onClose = ::finish,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        redirectLegacyLauncherIntent(intent)
    }

    private fun redirectLegacyLauncherIntent(intent: Intent?): Boolean {
        if (!LauncherShortcuts.isUninstallLaunch(intent)) return false
        startActivity(LauncherShortcuts.createUninstallLaunchIntent(this))
        finish()
        return true
    }

    private fun openHome() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    private fun openPlayback(dramaId: String, episode: Int) {
        startActivity(LauncherShortcuts.createPlaybackIntent(this, dramaId, episode))
        finish()
    }

    private fun openAppInfo() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName"),
            )
        )
        finish()
    }
}

@Composable
private fun UninstallRoute(
    activity: FragmentActivity,
    onHome: () -> Unit,
    onPlayback: (String, Int) -> Unit,
    onAppInfo: () -> Unit,
    onClose: () -> Unit,
) {
    val controller = rememberUninstallController()
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    var adInFlight by remember { mutableStateOf(false) }
    val offer = controller.offer

    BackHandler {
        if (adInFlight) return@BackHandler
        if (controller.page == UninstallPage.REASONS && controller.offer != null) {
            controller.showOffer()
        } else {
            onClose()
        }
    }

    LaunchedEffect(controller.page, offer?.branch) {
        if (controller.page == UninstallPage.OFFER && offer != null) {
            ReelPerksAnalytics.uninstallRetainLogicShow(logicType = offer.branch.wire)
            if (offer.branch == UninstallBranch.PRIVILEGE) {
                PlayerAutoClaimPopupOnlineConfig.setModeOverride(
                    PlayerAutoClaimPopupMode.RING_COMPLETE,
                )
            }
        }
    }

    when (controller.page) {
        UninstallPage.OFFER -> {
            if (offer == null) {
                Box(Modifier.fillMaxSize().background(BackgroundBlack), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SunsetAccent)
                }
            } else {
                UninstallOfferScreen(
                    offer = offer,
                    busy = adInFlight,
                    onBack = onClose,
                    onWithdrawNow = {
                        if (adInFlight) return@UninstallOfferScreen
                        adInFlight = true
                        ReelPerksAnalytics.uninstallRetainButtonClick(
                            clickButton = ReelPerksAnalytics.UninstallRetainButton.WITHDRAW_NOW,
                        )
                        scope.launch {
                            val target = controller.resolveRandomPlayback(language.tag)
                            if (target != null) {
                                showEpisodeAd(activity)
                                onPlayback(target.dramaId, target.episode)
                            } else {
                                onHome()
                            }
                        }
                    },
                    onUninstall = {
                        if (adInFlight) return@UninstallOfferScreen
                        adInFlight = true
                        ReelPerksAnalytics.uninstallRetainButtonClick(
                            clickButton = ReelPerksAnalytics.UninstallRetainButton.UNINSTALL_ANYWAY,
                        )
                        scope.launch {
                            val result = showUninstallRewarded(activity)
                            ReelPerksAnalytics.uninstallAdFinished(
                                stage = "offer",
                                result = result?.javaClass?.simpleName ?: "skipped",
                            )
                            adInFlight = false
                            controller.openReasons()
                        }
                    },
                )
            }
        }

        UninstallPage.REASONS -> UninstallReasonsScreen(
            selected = controller.selectedReason,
            busy = adInFlight,
            onBack = {
                if (controller.offer != null) controller.showOffer() else onClose()
            },
            onSelect = {
                controller.selectReason(it)
                ReelPerksAnalytics.uninstallReasonSelect(it.wire)
            },
            onContinue = {
                if (adInFlight) return@UninstallReasonsScreen
                adInFlight = true
                ReelPerksAnalytics.uninstallReasonButtonClick(
                    clickButton = ReelPerksAnalytics.UninstallReasonButton.CONTINUE_UNINSTALL,
                )
                scope.launch {
                    val result = showUninstallRewarded(activity)
                    ReelPerksAnalytics.uninstallAdFinished(
                        stage = "reasons",
                        result = result?.javaClass?.simpleName ?: "skipped",
                    )
                    adInFlight = false
                    onAppInfo()
                }
            },
            onKeep = {
                ReelPerksAnalytics.uninstallReasonButtonClick(
                    clickButton = ReelPerksAnalytics.UninstallReasonButton.KEEP_APP,
                )
                onHome()
            },
        )
    }
}

@Composable
private fun UninstallOfferScreen(
    offer: UninstallOffer,
    busy: Boolean,
    onBack: () -> Unit,
    onWithdrawNow: () -> Unit,
    onUninstall: () -> Unit,
) {
    val currency = LocalCurrencyController.current
    val isPrivilege = offer.branch == UninstallBranch.PRIVILEGE
    val balanceText = currency.format(offer.currentBalance)
    val targetText = currency.format(offer.withdrawalAmount)

    UninstallCard(
        title = stringResource(R.string.uninstall_before_title),
        icon = if (isPrivilege) R.drawable.sunset_trophy else R.drawable.sunset_wallet,
        onBack = onBack,
    ) {
        WarningPill(stringResource(if (isPrivilege) R.string.uninstall_privilege_badge else R.string.uninstall_progress_badge))
        Spacer(Modifier.height(12.dp))
        if (isPrivilege) {
            val headline = stringResource(R.string.uninstall_privilege_headline, targetText)
            Text(
                text = highlightValue(headline, targetText, 19.sp),
                color = Color.White, fontSize = 16.sp, lineHeight = 21.sp,
                fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            )
        } else {
            Text(
                stringResource(R.string.uninstall_progress_headline, offer.remainingEpisodes),
                color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center,
            )
            Text(targetText, color = CoinGold, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (isPrivilege) {
                stringResource(R.string.uninstall_privilege_description, currency.format(offer.grantedAmount.toDouble()), targetText)
            } else {
                stringResource(R.string.uninstall_progress_description)
            },
            color = MutedText, fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Column(
            Modifier.fillMaxWidth().background(CardBackground, RoundedCornerShape(14.dp)).padding(12.dp),
        ) {
            ProgressSummary(offer = offer, balanceText = balanceText)
            Spacer(Modifier.height(14.dp))
            OfferStatsCard(offer = offer, balanceText = balanceText, targetText = targetText)
        }
        Spacer(Modifier.height(20.dp))
        GradientButton(
            text = stringResource(R.string.uninstall_withdraw_now),
            busy = busy,
            onClick = onWithdrawNow,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.uninstall_anyway),
            color = MutedText,
            fontSize = 16.sp,
            modifier = Modifier.clickable(enabled = !busy, onClick = onUninstall).padding(4.dp),
        )
    }
}

@Composable
private fun ProgressSummary(offer: UninstallOffer, balanceText: String) {
    val currency = LocalCurrencyController.current
    val privilege = offer.branch == UninstallBranch.PRIVILEGE
    val currentBalanceLabel = stringResource(R.string.uninstall_current_balance)
    Row(verticalAlignment = Alignment.CenterVertically) {
        ProgressRing(
            progress = if (privilege) 1f else {
                val total = (offer.watchedEpisodes + offer.remainingEpisodes).coerceAtLeast(1)
                offer.watchedEpisodes.toFloat() / total.toFloat()
            },
            qualified = privilege,
            centerTop = offer.remainingEpisodes.toString(),
            centerBottom = if (privilege) {
                stringResource(R.string.uninstall_qualified)
            } else {
                stringResource(R.string.uninstall_episode_unit)
            },
        )
        Spacer(Modifier.size(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(
                text = if (privilege) stringResource(R.string.uninstall_limited_bonus)
                else stringResource(
                    R.string.uninstall_away_from_withdrawal,
                    currency.format(offer.withdrawalAmount),
                    offer.remainingEpisodes,
                ),
                color = MutedText,
                fontSize = 13.sp,
            )
            Text(
                text = buildAnnotatedString {
                    append(
                        if (privilege) "+"
                        else "$currentBalanceLabel: "
                    )
                    withStyle(SpanStyle(color = AccentOrange, fontWeight = FontWeight.Bold)) {
                        append(if (privilege) currency.format(offer.grantedAmount.toDouble()) else balanceText)
                    }
                },
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ProgressRing(
    progress: Float,
    qualified: Boolean,
    centerTop: String,
    centerBottom: String,
) {
    Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 7.dp.toPx()
            drawArc(
                color = Color(0xFF727272),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            drawArc(
                brush = AccentBrush,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (qualified) {
                Image(
                    painter = painterResource(R.drawable.ic_uninstall_complete),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.height(4.dp))
            } else {
                Text(
                    centerTop,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                centerBottom,
                color = if (qualified) Color.White else Color(0xFFB4B4B4),
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun OfferStatsCard(offer: UninstallOffer, balanceText: String, targetText: String) {
    val privilege = offer.branch == UninstallBranch.PRIVILEGE
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Stat(
            label = stringResource(if (privilege) R.string.uninstall_current_balance else R.string.uninstall_withdrawal_goal),
            value = if (privilege) balanceText else targetText,
            modifier = Modifier.weight(1f),
        )
        Stat(
            label = stringResource(if (privilege) R.string.uninstall_eligibility else R.string.uninstall_watch_more_to_go),
            value = if (privilege) stringResource(R.string.uninstall_qualified)
            else stringResource(R.string.uninstall_episode_short, offer.remainingEpisodes),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Color(0xFFA1A1A1), fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun WarningPill(text: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(Color(0xFF42261D))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(16.dp).background(AccentOrange, CircleShape), contentAlignment = Alignment.Center) {
            Text("!", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Text(text, color = AccentOrange, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun UninstallReasonsScreen(
    selected: UninstallReason,
    busy: Boolean,
    onBack: () -> Unit,
    onSelect: (UninstallReason) -> Unit,
    onContinue: () -> Unit,
    onKeep: () -> Unit,
) {
    BackHandler(enabled = !busy, onBack = onBack)
    UninstallCard(
        title = stringResource(R.string.uninstall_help_title),
        icon = R.drawable.tasks_watch,
        onBack = onBack,
    ) {
        Text(
            stringResource(R.string.uninstall_reason_question),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.uninstall_reason_subtitle), color = MutedText, fontSize = 14.sp)
        Spacer(Modifier.height(18.dp))
        reasonRows().forEach { (reason, labelRes) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CardBackground)
                    .clickable(enabled = !busy) { onSelect(reason) }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioMark(selected = selected == reason)
                Spacer(Modifier.size(10.dp))
                Text(
                    stringResource(labelRes),
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        GradientButton(
            text = stringResource(R.string.uninstall_continue),
            busy = busy,
            onClick = onContinue,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.uninstall_keep_app),
            color = SunsetAccent,
            fontSize = 16.sp,
            modifier = Modifier.clickable(enabled = !busy, onClick = onKeep).padding(4.dp),
        )
    }
}

@Composable
private fun reasonRows() = listOf(
    UninstallReason.WITHDRAWAL_COMPLICATED to R.string.uninstall_reason_withdrawal,
    UninstallReason.TOO_MANY_ADS to R.string.uninstall_reason_ads,
    UninstallReason.NOT_INTERESTED to R.string.uninstall_reason_shows,
    UninstallReason.PLAYBACK_ISSUES to R.string.uninstall_reason_playback,
    UninstallReason.OTHER to R.string.uninstall_reason_other,
)

@Composable
private fun RadioMark(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(18.dp)
            .then(
                if (selected) Modifier
                else Modifier.border(1.dp, Color.White, CircleShape)
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Image(
                painter = painterResource(R.drawable.ic_uninstall_select),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun UninstallCard(title: String, icon: Int, onBack: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(BackgroundBlack).systemBarsPadding().padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 343.dp).fillMaxWidth()
                .clip(RoundedCornerShape(22.dp)).background(RewardSurface)
                .border(1.dp, SunsetOutline, RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth()) {
                Image(painterResource(icon), null, Modifier.align(Alignment.Center).size(86.dp))
                Box(Modifier.size(44.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    Image(painterResource(R.drawable.ic_arrow_back), null, Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

@Composable
private fun GradientButton(text: String, busy: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(AccentBrush)
            .clickable(enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        } else {
            Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}


private suspend fun showUninstallRewarded(activity: FragmentActivity) = run {
    val app = activity.applicationContext as? ShortDramaApp
    withContext(Dispatchers.IO) { app?.awaitAdsInitialized() }
    showRewarded(activity, AdPositions.UNINSTALL)
}

private fun highlightValue(
    fullText: String,
    value: String,
    valueSize: androidx.compose.ui.unit.TextUnit,
) = buildAnnotatedString {
    val index = fullText.indexOf(value)
    if (index < 0) {
        append(fullText)
        return@buildAnnotatedString
    }
    append(fullText.substring(0, index))
    withStyle(SpanStyle(color = AccentOrange, fontSize = valueSize)) { append(value) }
    append(fullText.substring(index + value.length))
}
