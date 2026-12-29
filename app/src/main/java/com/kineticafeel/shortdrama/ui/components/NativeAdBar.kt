package com.kineticafeel.shortdrama.ui.components

import android.widget.FrameLayout
import android.view.ViewGroup
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import com.android.common.bill.ads.config.AdType
import com.android.common.bill.ads.ext.AdShowExt
import com.android.common.bill.ads.frequency.AdFrequencyController
import com.android.common.bill.ui.NativeAdStyleType
import com.kineticafeel.shortdrama.ad.isAdSlotAllowed
import kotlinx.coroutines.delay

/**
 * 信息流原生广告条：向 SDK 提供一个 [FrameLayout] 容器，由 [AdShowExt.showNativeAdInContainer]
 * 把原生广告视图注入其中（[NativeAdStyleType.STANDARD] 即 72dp 紧凑条）。
 *
 * 加载时机：
 *  - 广告在冷启动时已由 [com.android.common.bill.ads.PreloadController] 预加载，这里通常命中缓存
 *    秒出；缓存未就绪时 SDK 会现拉（带 7s 超时兜底）。
 *  - 回前台刷新：App 从后台回到前台（经历过 ON_STOP 再 ON_START）时换一条新广告重新竞价。
 *    冷启动首次进入前台不触发（首屏由首次加载负责），避免与首帧加载重复。
 *  - 定时刷新（可选）：[refreshIntervalMs] > 0 时每隔该间隔换一条新广告；计时挂在
 *    STARTED 生命周期上，退后台自动暂停、回前台重新计时。
 *
 * 展示形态：无填充时容器无子视图、自然测量为 0 高度，不占位、不改变宿主原貌（只有填充成功后才补
 * [filledPadding] 留白）。SDK 绑定时会先 removeAllViews 再 addView，刷新换新广告不会新旧叠加。
 * 容器始终挂进视图树以保证曝光统计正确。
 */
@Composable
fun NativeAdBar(
    position: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    refreshIntervalMs: Long = 0L,
    refreshOnForeground: Boolean = true,
    filledPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val slotEnabled = isAdSlotAllowed(context, position)
    val adEnabled = enabled && slotEnabled
    var filled by remember { mutableStateOf(false) }
    // 自增触发重新加载：首次加载 + 回前台/定时刷新各 +1，作为加载协程的 key。
    var reloadTick by remember { mutableIntStateOf(0) }
    val container = remember(context) {
        FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
    }

    if (adEnabled && refreshOnForeground) {
        // 回前台刷新：只有真正经历过一次 ON_STOP（切到后台）再 ON_START 才算回前台，
        // 冷启动首次 ON_START 不满足，避免与首帧加载重复拉取。
        DisposableEffect(lifecycleOwner) {
            var hasBackgrounded = false
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> hasBackgrounded = true
                    Lifecycle.Event.ON_START -> {
                        if (hasBackgrounded) {
                            hasBackgrounded = false
                            reloadTick++
                        }
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    // 定时刷新：每隔 refreshIntervalMs 先检查 SDK Native 总控频限，允许时才触发重新加载。
    // repeatOnLifecycle 保证退后台时计时协程取消、回前台从零重新计时：不会后台空转拉广告，
    // 也不会紧跟着回前台刷新立刻再刷一次。
    if (adEnabled && refreshIntervalMs > 0) {
        LaunchedEffect(lifecycleOwner, refreshIntervalMs) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(refreshIntervalMs)
                    if (isNativeTotalFrequencyAllowed()) {
                        reloadTick++
                    }
                }
            }
        }
    }

    LaunchedEffect(position, reloadTick, adEnabled) {
        // 展示前再读一次 Core 在线配置，避免初始化后的异步配置更新沿用旧快照。
        if (!enabled || !isAdSlotAllowed(context, position)) {
            container.removeAllViews()
            filled = false
            return@LaunchedEffect
        }
        // 每轮只尝试展示一次；刷新轮即便旧广告在展示，也会尝试拉新的，
        // 成功后 SDK 自动替换容器内容。
        val ok = runCatching {
            AdShowExt.showNativeAdInContainer(
                context,
                container,
                NativeAdStyleType.STANDARD,
                position,
            )
        }.getOrDefault(false)
        if (ok) {
            filled = true
        }
    }

    AndroidView(
        factory = { container },
        modifier = modifier
            .fillMaxWidth()
            .then(if (filled) Modifier.padding(filledPadding) else Modifier),
    )
}

private fun isNativeTotalFrequencyAllowed(): Boolean {
    return runCatching {
        AdFrequencyController.getTotalFrequencyStatus(AdType.NATIVE).canShow()
    }.getOrDefault(true)
}
