package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.i18n.AppLanguage
import net.corekit.core.ads.RevenueAdData
import net.corekit.core.ads.RevenueInfo
import net.corekit.core.log.CoreLogger
import net.corekit.core.report.ReportDataManager
import net.corekit.metrics.revenue.reportWithAttribution

private const val PLATFORM = "H5ad_game"
private const val EVENT = "ad_impression"

/** 列表首次成功加载时上报单次收益。分流和折扣交给普通广告的收益上报器。 */
internal fun reportOkSpinRevenue(
    sessionId: String,
    market: AppMarket,
    languageTag: String,
    originalUrl: String,
    usd: Double,
) {
    if (!usd.isFinite() || usd <= 0.0 || originalUrl.isBlank()) return

    val data = RevenueAdData(
        revenue = RevenueInfo(usd, "USD"),
        adRevenueNetwork = PLATFORM,
        adRevenueUnit = originalUrl,
        adRevenuePlacement = originalUrl,
        adFormat = "Fix",
        platform = PLATFORM,
    )
    val attribution = regionalAnalyticsValues(
        EVENT,
        mapOf(
            "ad_platform" to data.platform,
            "position" to ReelPerksAnalytics.Page.TASKS,
            "session_id" to sessionId,
            "ad_session_id" to sessionId,
            "revenue_type" to "estimated",
        ),
        AppLanguage.fromTag(languageTag),
        market,
    )
    // Firebase 由收益上报器选择事件名，这里只给数数发送一次原值。
    runCatching {
        val fields = attribution + mapOf(
            "ad_source" to data.adRevenueNetwork,
            "ad_unit_name" to data.adRevenueUnit,
            "ad_format" to data.adFormat,
            "value" to data.revenue.value,
            "currency" to data.revenue.currencyCode,
        )
        ReportDataManager.reportDataByName("ThinkingData", EVENT, fields)
    }.onFailure { CoreLogger.w("OkSpin: ad_impression failed", it) }

    data.reportWithAttribution(attribution)
}
