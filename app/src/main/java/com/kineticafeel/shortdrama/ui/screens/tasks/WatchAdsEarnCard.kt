package com.kineticafeel.shortdrama.ui.screens.tasks

import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.economy.WATCH_ADS_SOURCE
import com.kineticafeel.shortdrama.data.economy.rewardBusinessDay
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.LocalRewardClaimFlow
import com.kineticafeel.shortdrama.ui.components.RewardAd
import com.kineticafeel.shortdrama.ui.components.RewardCoinIcon
import com.kineticafeel.shortdrama.ui.components.WalletDialogAction
import com.kineticafeel.shortdrama.ui.components.coinCount
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.corekit.metrics.data.AdDisplayAttempt

@Composable
internal fun WatchAdsEarnCard(
    rewards: List<Long>,
    wallet: RewardWallet,
    day: Long,
    market: AppMarket,
    doublingEnabled: Boolean,
    tabVisible: Boolean,
    resumed: Boolean,
    covered: Boolean,
) {
    if (rewards.isEmpty()) return

    val context = LocalContext.current
    val flow = LocalRewardClaimFlow.current
    val scope = rememberCoroutineScope()
    val count by remember(wallet, day) { wallet.watchAdsClaimedCount(day) }.collectAsState(null)
    val list = rememberLazyListState()
    val language = LocalAppLanguage.current.contentTag
    var visible by remember { mutableStateOf(false) }
    var reported by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var pendingSlot by remember { mutableStateOf<Int?>(null) }
    val receiptBusy = flow?.busy == true || flow?.dialog != null

    val appLifecycle = remember { ProcessLifecycleOwner.get().lifecycle }
    DisposableEffect(appLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) reported = false
        }
        appLifecycle.addObserver(observer)
        onDispose { appLifecycle.removeObserver(observer) }
    }
    LaunchedEffect(tabVisible, resumed, covered, visible, receiptBusy, count) {
        if (!tabVisible) reported = false
        if (tabVisible && resumed && !covered && visible && !receiptBusy && count != null && !reported) {
            reported = true
            ReelPerksAnalytics.walletEvent("reward_module_view",
                mapOf("module" to WATCH_ADS_SOURCE, "claimed_count" to count))
        }
    }

    LaunchedEffect(day, count, rewards.size) {
        val next = count ?: return@LaunchedEffect
        if (next !in list.layoutInfo.visibleItemsInfo.map { it.index }) {
            list.scrollToItem((next - 4).coerceIn(0, rewards.lastIndex))
        }
    }

    fun claim(requestedSlot: Int?) {
        val claimFlow = flow ?: return
        if (preparing || receiptBusy || pendingSlot != null) return
        val businessDay = rewardBusinessDay(System.currentTimeMillis())
        if (day != businessDay) return
        preparing = true
        scope.launch {
            try {
                val claim = wallet.prepareWatchAdsClaim(businessDay, rewards, requestedSlot) ?: return@launch
                val attempt = AdDisplayAttempt(AdPositions.WATCH_ADS_EARN, UUID.randomUUID().toString())
                claimFlow.claim(
                    id = claim.grantId,
                    market = market,
                    ad = RewardAd.REQUIRED_INTERSTITIAL,
                    position = attempt.position,
                    adAttempt = attempt,
                    onStarted = {
                        pendingSlot = claim.slot
                        ReelPerksAnalytics.walletEvent("reward_action_click", mapOf(
                            "action" to if (requestedSlot == null) "watch_ads_ad_button_click" else "watch_ads_coin_click",
                            "source_page" to "tasks",
                            "action_id" to attempt.actionId,
                            "coin_slot_index" to claim.slot,
                        ))
                    },
                    onFinished = { pendingSlot = null },
                ) { shown ->
                    wallet.grantWatchAdsCoins(
                        claim, market, System.currentTimeMillis(),
                        interstitialShown = shown, adSessionId = attempt.impressionSessionId,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, context.appLocalizedContext().getString(R.string.reward_claim_error), Toast.LENGTH_SHORT).show()
            } finally {
                preparing = false
            }
        }
    }

    val claiming = preparing || pendingSlot != null
    val available = count?.let { it < rewards.size } == true && !receiptBusy && !claiming &&
        tabVisible && resumed && !covered
    Column(
        Modifier.fillMaxWidth().onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }
            .watchAdsBackground()
            .padding(top = 2.dp, bottom = 11.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.watch_ads_title), color = Color(0xFFFEFEFE),
                    fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 21.sp,
                    style = LocalTextStyle.current.copy(
                        shadow = Shadow(Color(0xFFFFB16D), blurRadius = with(LocalDensity.current) { 5.8.dp.toPx() }),
                    ),
                )
                Text(stringResource(if (doublingEnabled) R.string.watch_ads_subtitle_double else R.string.watch_ads_subtitle),
                    color = Color(0xFFCFBBB6), fontSize = 12.sp, lineHeight = 14.sp)
            }
            Image(
                painterResource(R.drawable.watch_ads_clapper), null,
                Modifier.align(Alignment.Top).size(91.dp, 61.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val gap = 6.dp
                val slotWidth = ((maxWidth - gap * 4) / 5).coerceAtLeast(29.dp)
                LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(gap)) {
                    itemsIndexed(rewards) { index, amount ->
                        val slot = index + 1
                        val claimed = slot <= (count ?: 0)
                        val pending = slot == pendingSlot
                        val next = index == count
                        WatchAdsCoinSlot(coinCount(amount, language), claimed, pending, next,
                            enabled = available && next, onClick = { claim(slot) }, modifier = Modifier.width(slotWidth))
                    }
                }
            }
            if (rewards.size > 5) {
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp), tint = Color.White)
            }
            Spacer(Modifier.width(5.dp))
            Spacer(Modifier.width(1.dp).height(72.dp).background(Color.White.copy(alpha = 0.12f)))
            Spacer(Modifier.width(3.dp))
            val finished = (count ?: 0) >= rewards.size
            WalletDialogAction(
                text = stringResource(if (finished) R.string.watch_ads_completed else R.string.tasks_claim),
                onClick = { claim(null) },
                busy = false,
                enabled = available,
                disabledBackground = if (claiming && !finished) Color(0xFF9E533A) else null,
                minHeight = 40.dp,
                horizontalPadding = 5.dp,
                labelFontSize = if (finished) 12.sp else 13.sp,
                modifier = Modifier.width(82.dp)
                    .watchAdsClaimPulse(enabled = available && visible),
            )
        }
    }
}

private fun Modifier.watchAdsBackground(): Modifier {
    val shape = RoundedCornerShape(16.dp)
    return clip(shape).background(Brush.linearGradient(listOf(Color(0xFF542318), Color(0xFF29191A))))
        .border(1.dp, Color(0xFF984426), shape)
}

@Composable
private fun Modifier.watchAdsClaimPulse(enabled: Boolean): Modifier {
    if (!enabled) return this

    val loop = rememberInfiniteTransition(label = "watchAdsClaim")
    val cycleMillis = 1800
    val scale by loop.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(keyframes {
            durationMillis = cycleMillis
            1f at 0 using FastOutSlowInEasing
            1.08f at 340
            1.08f at 540 using FastOutSlowInEasing
            1f at 940
        }),
        label = "claimScale",
    )
    val tilt by loop.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(keyframes {
            durationMillis = cycleMillis
            0f at 260
            -2.5f at 340
            2f at 440
            -1f at 530
            0f at 620
        }),
        label = "claimTilt",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
        rotationZ = tilt
    }
}

@Composable
private fun WatchAdsCoinSlot(
    amount: String,
    claimed: Boolean,
    pending: Boolean,
    next: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    val highlighted = next && !pending
    val background = if (highlighted) {
        Brush.verticalGradient(listOf(Color(0xFF84401B), Color(0xFF4F221A)))
    } else {
        SolidColor(Color(0x82100B0C))
    }
    Column(
        modifier.heightIn(min = 62.dp).alpha(if (claimed) 0.46f else 1f).clip(shape)
            .background(background)
            .border(1.dp, if (highlighted) Color(0xF0FFB44C) else Color(0x26FFFFFF), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 2.dp, end = 2.dp, top = 7.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(25.dp), contentAlignment = Alignment.Center) {
            if (pending) {
                val grayscale = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
                Image(painterResource(R.drawable.sunset_coin), null, Modifier.size(25.dp), colorFilter = grayscale)
            } else {
                RewardCoinIcon(Modifier.size(25.dp))
            }
            if (claimed) {
                Image(
                    painterResource(R.drawable.ic_watch_ads_claimed),
                    contentDescription = stringResource(R.string.watch_ads_completed),
                    modifier = Modifier.absoluteOffset(x = 8.dp, y = 9.dp).size(13.dp),
                )
            }
        }
        val labelColor = when {
            claimed -> Color(0xFFD9CDD0)
            pending -> Color(0xFFAB9CAD)
            else -> Color(0xFFFFCB65)
        }
        ProvideTextStyle(TextStyle(lineHeight = 18.sp)) {
            FittedAmountText("+$amount", labelColor, 11.5.sp, FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}
