package com.kineticafeel.shortdrama.mmup

import java.math.BigDecimal
import java.util.Locale
import net.corekit.core.ads.RevenueAdData
import org.json.JSONObject

internal fun RevenueAdData.toMmupCallbackJson(attribution: Map<String, String?>): JSONObject {
    require(revenue.value.isFinite() && revenue.value >= 0.0) { "Invalid ad revenue" }
    val type = when (adFormat.lowercase(Locale.ROOT)) {
        "rewarded", "reward", "rewarded_video" -> "Rewarded"
        "interstitial" -> "Interstitial"
        "banner" -> "Banner"
        "native", "full_native", "fullnative", "fullscreen_native" -> "Native"
        "splash", "app_open", "appopen", "app_open_ad" -> "Splash"
        else -> throw IllegalArgumentException("Unsupported ad format: $adFormat")
    }
    return JSONObject().apply {
        put("revenue", BigDecimal.valueOf(revenue.value))
        put("currency", revenue.currencyCode)
        put("adType", type)
        put("platform", platform)
        put("adUnitId", adRevenueUnit)
        put("adSource", adRevenueNetwork)
        put("adSourceId", adSourceId)
        put("extra_info", JSONObject().apply {
            put("ad_network", attribution["network"].orEmpty())
            put("campaign", attribution["campaign"].orEmpty())
            put("ad_group", attribution["adgroup"].orEmpty())
            put("creative", attribution["creative"].orEmpty())
        }.toString())
    }
}
