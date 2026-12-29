package com.kineticafeel.shortdrama.mmup

import net.corekit.core.ads.RevenueAdData
import net.corekit.core.log.CoreLogger
import net.corekit.metrics.adjust.AdjustTracker
import org.json.JSONObject

/** 仅在对应项目 SDK 成功初始化后安装实现；SDK 随包随机化，不能使用其他应用的实现。 */
internal interface MmupAdGateway {
    fun onImpression(payload: JSONObject)
    fun onClick(payload: JSONObject)
}

internal class MmupAdDispatcher(
    private val enabled: () -> Boolean,
    private val gateway: () -> MmupAdGateway?,
    private val attribution: () -> Map<String, String?>,
    private val onFailure: (Throwable) -> Unit,
) {
    fun report(data: RevenueAdData, click: Boolean) {
        // SDK 失败不得阻断广告回调或现有收益入账。
        runCatching {
            if (!enabled()) return
            val sdk = gateway() ?: return
            val payload = data.toMmupCallbackJson(attribution())
            if (click) sdk.onClick(payload) else sdk.onImpression(payload)
        }.onFailure(onFailure)
    }
}

internal object MmupAdReporter {
    @Volatile
    private var initializedGateway: MmupAdGateway? = null

    private val dispatcher = MmupAdDispatcher(
        enabled = { MmupIntegration.isReportingEnabled() },
        gateway = { initializedGateway },
        attribution = { AdjustTracker.retrieveAttributionInfo() },
        onFailure = { CoreLogger.w("MMUp: ad callback failed", it) },
    )

    /** 由项目专属 SDK 初始化成功的代码调用，未安装时不会产生任何上报。 */
    fun installInitializedGateway(gateway: MmupAdGateway) {
        initializedGateway = gateway
    }

    fun clearGateway() {
        initializedGateway = null
    }

    fun onAdRevenue(data: RevenueAdData) = dispatcher.report(data, click = false)
    fun onAdClick(data: RevenueAdData) = dispatcher.report(data, click = true)
}
