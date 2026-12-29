package com.kineticafeel.shortdrama.ui.screens.splash

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RealPayoutRoute
import com.kineticafeel.shortdrama.config.SplashTaglineConfigLoader
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import kotlinx.coroutines.delay
import kotlin.random.Random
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.ui.components.BrandWordmark
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import kotlin.math.roundToInt

private val SplashProgress = Color(0xFF735AFB)
private val SplashTrack = Color(0x33FFFFFF)
private val SplashLogoShape = RoundedCornerShape(16.dp)

/**
 * DramaPluse 启动页，对应 Figma 节点 7067:1786。
 *
 * 设计画布为 375×812：Logo 顶部位于画布的 26.1%，进度条距离画布底部约 71dp。
 * 页面仍使用启动广告加载进度 [progress]，因此进度条和百分比是真实而非固定的演示值。
 */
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
        val splashHeight = maxHeight
        Image(
            painter = painterResource(R.drawable.img_reelperks_splash_bg),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alignment = Alignment.Center,
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = splashHeight * 0.261f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .shadow(
                        elevation = 4.dp,
                        shape = SplashLogoShape,
                        ambientColor = Color(0x404F6CFF),
                        spotColor = Color(0x404F6CFF),
                    )
                    .clip(SplashLogoShape),
            ) {
                Image(
                    painter = painterResource(R.drawable.img_reelperks_splash_mark),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier
                        .offset(x = 15.29.dp, y = 7.96.dp)
                        .width(85.888.dp)
                        .height(93.608.dp),
                    contentScale = ContentScale.Fit,
                )
            }

            Spacer(Modifier.height(24.dp))

            BrandWordmark(fontSize = 32.sp)

            Spacer(Modifier.height(16.dp))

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
                    text = text,
                    color = Color(0xFF666666),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        val progressFraction = progress.coerceIn(0f, 1f)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = splashHeight * (71f / 812f)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(220.dp)
                    .height(8.dp)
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

            Spacer(Modifier.height(10.dp))

            Text(
                text = "${(progressFraction * 100).roundToInt()}%",
                color = Color.White,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
