package com.kineticafeel.shortdrama.ui.components

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.RemaxAds
import com.kineticafeel.shortdrama.ad.awaitBidInventory
import com.kineticafeel.shortdrama.ad.isAdSlotAllowed
import com.kineticafeel.shortdrama.ad.renderer.RemaxAdRenderers
import com.kineticafeel.shortdrama.ad.startBidEvents
import com.kineticafeel.shortdrama.ad.trackAdRequest
import com.kineticafeel.shortdrama.ad.withAdSubmission
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.ui.pip.findActivity
import com.remax.ads.AdConfig
import com.remax.ads.AdDisplayListener
import com.remax.ads.AdFailure
import com.remax.ads.AdFormat
import com.remax.ads.AdTarget
import com.remax.ads.AdUnit
import com.remax.ads.BannerCollapsible
import com.remax.ads.BannerSize
import com.remax.ads.Limit
import com.remax.ads.Money
import com.remax.ads.Placement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.corekit.core.controller.ChannelUserController.UserChannelType
import net.corekit.core.log.CoreLogger

/** 原有业务位默认保持原生，横幅按同一容器的实际可用宽度创建独立尺寸的库存。 */
enum class AdBarFormat {
    NATIVE, STANDARD, ADAPTIVE, COLLAPSIBLE_TOP, COLLAPSIBLE_BOTTOM;

    /** 固定尺寸不足 320dp 时不能显示；自适应尺寸不能把 0dp 传给 SDK。 */
    internal fun fits(widthDp: Int): Boolean = when (this) {
        STANDARD -> widthDp >= 320
        else -> widthDp > 0
    }

    /** 可折叠横幅是自适应尺寸的一个选项，只有 Google 支持展开方向。 */
    internal fun bannerSize(widthDp: Int): BannerSize? = when (this) {
        NATIVE -> null
        STANDARD -> BannerSize.Standard
        ADAPTIVE -> BannerSize.Adaptive(widthDp)
        COLLAPSIBLE_TOP -> BannerSize.Adaptive(widthDp, BannerCollapsible.TOP)
        COLLAPSIBLE_BOTTOM -> BannerSize.Adaptive(widthDp, BannerCollapsible.BOTTOM)
    }
}

/** 仅联调首页广告条，重启后恢复原生。 */
internal object MainAdBarDebug {
    var format by mutableStateOf(AdBarFormat.NATIVE)
        private set

    fun next() {
        if (BuildConfig.FLAVOR == "dev") {
            val formats = AdBarFormat.entries
            format = formats[(format.ordinal + 1) % formats.size]
        }
    }
}

/** SDK 解析时已过滤广告位、平台开关和固定源。只额外排除明确停投的零额度，勿因一次曝光用完额度撤下当前素材。 */
internal fun AdConfig.adBarUnits(format: AdFormat, resolved: List<AdUnit>): Set<AdUnit> {
    fun Limit?.disabled() = this != null && (shows <= 0 || clicks <= 0)
    if (totals[format].disabled()) return emptySet()
    return resolved.filterTo(mutableSetOf()) { !limits[Placement(it.platform, format)].disabled() }
}

/** 每个容器只维护一个前台任务。退后台取消还在等库存的请求，回前台后按场景重新计时。 */
internal class AdBarRefresh(private val refreshOnForeground: Boolean, private val intervalMs: Long) {
    private var firstRequest = true

    suspend fun whileStarted(canRefresh: () -> Boolean, request: suspend () -> Unit) = coroutineScope {
        fun load() = launch {
            request()
            firstRequest = false
        }
        var pending = if (firstRequest || refreshOnForeground) load() else null
        while (intervalMs > 0) {
            delay(intervalMs)
            if (pending?.isActive != true && canRefresh()) pending = load()
        }
    }
}

/**
 * 原生条和横幅共用容器。无填充时只保留调用方的导航栏避让，刷新失败时沿用仍在展示的旧素材。
 * 仅订阅当前位的有效开关，在线配置中其它字段的改变由 SDK 处理，不额外触发换帧。
 */
@Composable
fun NativeAdBar(
    position: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    refreshIntervalMs: Long = 0L,
    refreshOnForeground: Boolean = true,
    filledPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    format: AdBarFormat = if (position == AdPositions.MAIN_NATIVE) MainAdBarDebug.format else AdBarFormat.NATIVE,
) {
    val snapshot by RemaxAds.appliedSnapshot.collectAsState()
    val channel by DramaContentChannelController.channel.collectAsState()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 初始化、归因切换及广告位关闭期间仍保留调用方的导航栏避让。
        if (!enabled || snapshot?.paid != (channel == UserChannelType.PAID)) return@BoxWithConstraints
        val ads = RemaxAds.instance ?: return@BoxWithConstraints
        val config by ads.configFlow.collectAsState()
        if (!config.slotPolicy.isAllowed(position)) return@BoxWithConstraints

        // 使用加上留白后实际剩余的宽度，避免横竖屏切换、分屏时仍按整屏宽度请求。
        val direction = LocalLayoutDirection.current
        val widthDp = (maxWidth - filledPadding.calculateLeftPadding(direction) -
            filledPadding.calculateRightPadding(direction)).value.toInt()
        val removeHorizontalPadding = format == AdBarFormat.STANDARD && !format.fits(widthDp)
        if (!format.fits(if (removeHorizontalPadding) maxWidth.value.toInt() else widthDp)) return@BoxWithConstraints
        val size = format.bannerSize(widthDp)
        val adFormat = if (size == null) AdFormat.NATIVE else AdFormat.BANNER
        val units = remember(ads, config, position, adFormat) {
            config.adBarUnits(adFormat, ads.resolveUnits(position, adFormat))
        }
        if (units.isEmpty()) return@BoxWithConstraints
        // SDK 更新库存时不会移除已展示的视图。实际单元切换或停投后要释放旧会话和平台自刷。
        key(LocalContext.current, position, size, channel, units) {
            AdBarContent(
                position = position,
                bannerSize = size,
                refreshIntervalMs = refreshIntervalMs,
                refreshOnForeground = refreshOnForeground,
                filledPadding = if (removeHorizontalPadding) {
                    PaddingValues(top = filledPadding.calculateTopPadding(), bottom = filledPadding.calculateBottomPadding())
                } else filledPadding,
            )
        }
    }
}

/** 只在开关和宿主允许时挂载，退出组合、切换位置或尺寸后释放旧会话和平台刷新。 */
@Composable
private fun AdBarContent(
    position: String,
    bannerSize: BannerSize?,
    refreshIntervalMs: Long,
    refreshOnForeground: Boolean,
    filledPadding: PaddingValues,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return
    val lifecycleOwner = LocalLifecycleOwner.current
    val ads = RemaxAds.instance ?: return
    val format = if (bannerSize == null) AdFormat.NATIVE else AdFormat.BANNER
    var filled by remember(position, bannerSize) { mutableStateOf(false) }
    val container = remember(context) {
        FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
    }

    DisposableEffect(ads, container, position, bannerSize) {
        onDispose { ads.release(container) }
    }

    LaunchedEffect(ads, container, lifecycleOwner, position, bannerSize, refreshOnForeground, refreshIntervalMs) {
        // 播放器定时刷新仍受总频控约束，平台自刷横幅无需另设定时器。
        val refresh = AdBarRefresh(refreshOnForeground, if (bannerSize == null) refreshIntervalMs else 0L)
        val slot = if (bannerSize == null) ads.native(position) else ads.banner(position, bannerSize)
        val listener = object : AdDisplayListener {
            // 官方池异步取广告时，show 返回之前容器里还没有子视图。
            override fun onImpression(value: Money) {
                filled = container.childCount > 0
            }

            // SDK 先解绑视图再通知关闭或失败，按容器现状收起留白，不让旧回调误清新素材。
            override fun onClose() {
                filled = container.childCount > 0
            }

            override fun onError(failure: AdFailure) {
                filled = container.childCount > 0
            }
        }
        fun canShow() = !activity.isFinishing && !activity.isDestroyed && isAdSlotAllowed(context, position)
        suspend fun request() {
            if (!canShow()) return
            try {
                withAdSubmission(position, format) { onSubmit ->
                    // 超时或无填充仍提交一次展示，由 SDK 记录请求和失败，成功后自动补货。
                    val round = ads.startBidEvents(position, format, slot)
                    ads.awaitBidInventory(position, format, slot)
                    round?.closeWindow()
                    if (!canShow()) return@withAdSubmission
                    val target = if (bannerSize == null) {
                        AdTarget.Native(activity, container, RemaxAdRenderers.compact)
                    } else {
                        AdTarget.Banner(activity, container)
                    }
                    // 只记录手动发起的竞价，平台内部刷新由 SDK 产生独立会话。
                    val failure = round?.finish(slot.peekBids())
                    trackAdRequest(position, format, ads.frequencyStatus(format).total.blockers, bidFailure = failure) {
                        slot.show(target, listener)
                    }.also { onSubmit() }
                    // 同步未填充时旧素材仍可能在展示，不能单看 ShowResult 推断是否留白。
                    filled = container.childCount > 0
                }
            } catch (cancelled: CancellationException) {
                // 离场或切换规格取消等待，禁止迟到结果重新绑定。
                throw cancelled
            } catch (error: Exception) {
                CoreLogger.w("ReMax: 广告条展示失败 position=$position", error)
            }
        }
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            refresh.whileStarted({ ads.frequencyStatus(format).total.blockers.isEmpty() }, ::request)
        }
    }

    AndroidView(
        factory = { container },
        modifier = Modifier
            .fillMaxWidth()
            .then(if (filled) Modifier.padding(filledPadding) else Modifier),
    )
}
