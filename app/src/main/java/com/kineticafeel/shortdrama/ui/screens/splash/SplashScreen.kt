package com.kineticafeel.shortdrama.ui.screens.splash

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RealPayoutRoute
import com.kineticafeel.shortdrama.config.SplashTaglineConfigLoader
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import kotlin.random.Random
import kotlinx.coroutines.delay

private val SplashTrack = Color(0x21FFF0EB)
private val SplashProgress = Brush.horizontalGradient(
    0f to Color(0xFFFF3B38), 0.56f to Color(0xFFFF642D),
    0.9f to Color(0xFFFF9F4D), 1f to Color(0xFFFFD195),
)

@Composable
fun SplashScreen(progress: Float, moneyEnabled: Boolean, modifier: Modifier = Modifier) {
    TrackReelPerksPage(ReelPerksAnalytics.Page.SPLASH)
    val context = LocalContext.current.applicationContext
    val appLanguage = LocalAppLanguage.current
    val taglineConfig = remember(context) { SplashTaglineConfigLoader.load(context) }
    val moneyTaglines = taglineConfig.taglines
    val market = AppMarket.current(appLanguage)
    val paymentMethod = when (market.payoutRoute) {
        RealPayoutRoute.UNITED_STATES -> "Tremendous"
        RealPayoutRoute.BRAZIL -> "PIX"
        RealPayoutRoute.INDONESIA -> "DANA / OVO / ShopeePay"
        null -> market.paymentChannel
    }
    val moneyTaglineTexts = remember(moneyEnabled, appLanguage, moneyTaglines, paymentMethod) {
        if (moneyEnabled) {
            moneyTaglines.mapNotNull {
                it.localized(appLanguage.contentTag).replace("{payment_method}", paymentMethod).takeIf(String::isNotBlank)
            }
        } else {
            emptyList()
        }
    }
    var moneyTaglineIndex by remember(moneyTaglineTexts) { mutableStateOf(0) }
    LaunchedEffect(moneyEnabled, moneyTaglineTexts) {
        moneyTaglineIndex = 0
        if (!moneyEnabled || moneyTaglineTexts.size <= 1) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(1000L, 1500L + 1))
            moneyTaglineIndex = (moneyTaglineIndex + 1) % moneyTaglineTexts.size
        }
    }
    val moneyTagline = moneyTaglineTexts.getOrNull(moneyTaglineIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(BackgroundBlack)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Image(
            painterResource(R.drawable.sunset_light),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        Image(
            painterResource(R.drawable.sunset_mark),
            contentDescription = stringResource(R.string.app_name),
            modifier = Modifier.align(Alignment.Center).offset(y = -maxHeight * 0.062f)
                .size(minOf(168.dp, maxWidth * 0.45f)),
        )
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = maxHeight * 0.101f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 标语：金钱功能开启时从首条开始，随开屏时长持续轮换。
            val tagline = moneyTagline ?: run {
                listOf(
                    stringResource(R.string.splash_watch),
                    stringResource(R.string.splash_binge),
                    stringResource(R.string.splash_enjoy),
                )
            }.joinToString(" · ")
            AnimatedContent(
                targetState = tagline,
                transitionSpec = {
                    val enter = fadeIn(tween(260)) +
                        slideInVertically(tween(260)) { height -> height / 2 }
                    val exit = fadeOut(tween(180)) +
                        slideOutVertically(tween(180)) { height -> -height / 2 }
                    enter togetherWith exit using SizeTransform(clip = false)
                },
                label = "splashTagline",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            ) { text ->
                Text(
                    text = text.uppercase(java.util.Locale.getDefault()),
                    color = Color(0xC2E9D8D1),
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    letterSpacing = 1.6.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(22.dp))
            val progressFraction = progress.coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .width(112.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(100))
                    .background(SplashTrack),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progressFraction)
                        .clip(RoundedCornerShape(100))
                        .background(SplashProgress),
                )
            }

        }
    }
}
