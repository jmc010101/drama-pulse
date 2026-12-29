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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
            .padding(start = 9.dp, end = 7.5.dp, top = 4.dp, bottom = 18.5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.watch_ads_title), color = Color(0xFFFEFEFE),
                    fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 21.sp,
                    style = LocalTextStyle.current.copy(
                        shadow = Shadow(Color(0xFFFFB16D), blurRadius = with(LocalDensity.current) { 5.8.dp.toPx() }),
                    ),
                )
                Text(stringResource(if (doublingEnabled) R.string.watch_ads_subtitle_double else R.string.watch_ads_subtitle),
                    color = Color(0xFFB6A9C5), fontSize = 12.sp, lineHeight = 14.sp)
            }
            Image(painterResource(R.drawable.watch_ads_clapper), null, Modifier.size(89.dp, 61.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val gap = 7.5.dp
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
            Spacer(Modifier.width(1.dp).height(54.dp).background(Color.White.copy(alpha = 0.1f)))
            Spacer(Modifier.width(6.dp))
            val finished = (count ?: 0) >= rewards.size
            WalletDialogAction(
                text = stringResource(if (finished) R.string.watch_ads_completed else R.string.tasks_claim),
                onClick = { claim(null) },
                busy = false,
                enabled = available,
                disabledBackground = if (claiming && !finished) Color(0xFF695ABA) else null,
                minHeight = 34.dp,
                horizontalPadding = 5.dp,
                labelFontSize = if (finished) 12.sp else 14.sp,
                modifier = Modifier.width(if (finished) 87.dp else 72.dp)
                    .watchAdsClaimPulse(enabled = available && visible),
            )
        }
    }
}

private fun Modifier.watchAdsBackground(): Modifier = drawWithCache {
    val border = 2.dp.toPx()
    val corner = CornerRadius(14.dp.toPx())
    val outer = Size(size.width + 2 * border, size.height + 2 * border)
    val origin = Offset(-border, -border)
    val rim = Brush.linearGradient(listOf(Color(0xFF962FBF), Color(0xFF55137A)))
    val gleam = listOf(Color.Transparent, Color(0xFFE393FF), Color.Transparent)
    val top = Brush.horizontalGradient(gleam, size.width * .13f, size.width * .49f)
    val bottom = Brush.horizontalGradient(gleam, size.width * .52f, size.width * .83f)
    onDrawBehind {
        drawRoundRect(rim, origin, outer, corner)
        drawRoundRect(Color(0xE6B851FE), origin, outer, corner)
        drawRect(top, Offset(0f, -border), Size(size.width, border))
        drawRect(bottom, Offset(0f, size.height), Size(size.width, border))
    }
}.clip(RoundedCornerShape(12.dp)).background(Color(0xFF310E47)).drawWithCache {
    // 四边保持固定的内发光宽度，文案换行时不拉伸光晕。
    val glowWidth = 20.dp.toPx()
    fun stops(length: Float): Array<Pair<Float, Color>> {
        val edge = (glowWidth / length).coerceAtMost(.5f)
        val glow = Color(0xFFB851FE)
        return arrayOf(
            0f to glow.copy(alpha = .42f), edge * .4f to glow.copy(alpha = .15f),
            edge to glow.copy(alpha = 0f), 1f - edge to glow.copy(alpha = 0f),
            1f - edge * .4f to glow.copy(alpha = .15f), 1f to glow.copy(alpha = .42f),
        )
    }
    val horizontal = Brush.horizontalGradient(*stops(size.width))
    val vertical = Brush.verticalGradient(*stops(size.height))
    onDrawBehind {
        drawRect(horizontal)
        drawRect(vertical)
    }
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
    val shape = RoundedCornerShape(7.5.dp)
    val highlighted = next && !pending
    val background = when {
        highlighted -> Brush.verticalGradient(listOf(Color(0xFF7B3D3D), Color(0xFF48274C)))
        else -> Brush.verticalGradient(listOf(Color(0xFF2C103E), Color(0xFF29103F)))
    }
    val border = when {
        claimed -> Brush.verticalGradient(listOf(Color(0xFF5C5161), Color(0xFF423647)))
        highlighted -> Brush.linearGradient(listOf(Color(0xFFFFE57C), Color(0xFFFFBE4F), Color(0xFFFFE57C)))
        else -> Brush.verticalGradient(listOf(Color(0xFF73388E), Color(0xFF54236B)))
    }
    Column(
        modifier.heightIn(min = 58.5.dp).clip(shape)
            .background(background, alpha = if (claimed) .5f else 1f)
            .border(if (highlighted) .75.dp else 1.dp, border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 2.dp, end = 2.dp, top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        when {
            claimed -> Box(contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.watch_ads_claimed_coin), null, Modifier.size(24.dp))
                Image(
                    painterResource(R.drawable.watch_ads_claimed_mark),
                    contentDescription = stringResource(R.string.watch_ads_completed),
                    modifier = Modifier.offset(x = 8.dp, y = 7.dp).size(11.dp),
                )
            }
            pending -> {
                val grayscale = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
                Image(painterResource(R.drawable.reward_receipt_coin), null, Modifier.size(24.dp), colorFilter = grayscale)
            }
            else -> RewardCoinIcon(Modifier.size(24.dp).drawWithCache {
                val radius = 17.dp.toPx()
                val glow = Brush.radialGradient(
                    0.5f to Color(0xCCFFAE00), 0.7f to Color(0x66FFAE00), 1f to Color(0x00FFAE00),
                    radius = radius,
                )
                onDrawBehind { drawCircle(glow, radius) }
            })
        }
        val labelColor = when {
            claimed -> Color(0xFF848381)
            pending -> Color(0xFFAB9CAD)
            else -> Color(0xFFFFC118)
        }
        FittedAmountText("+$amount", labelColor, 12.sp, FontWeight.Medium, textAlign = TextAlign.Center)
    }
}
