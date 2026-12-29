package net.corekit.metrics.revenue

import net.corekit.core.ads.RevenueAdData
import net.corekit.core.ads.RevenueAdManager

// Core 的 RevenueAdData 没有扩展字段。RevenueAdManager 同步分发，归因只在本次调用内有效。
private val current = ThreadLocal<Pair<RevenueAdData, Map<String, Any>>>()

fun RevenueAdData.reportWithAttribution(fields: Map<String, Any>) {
    val previous = current.get()
    current.set(this to fields)
    try {
        RevenueAdManager.reportAdRevenue(this)
    } finally {
        if (previous == null) current.remove() else current.set(previous)
    }
}

val RevenueAdData.attribution: Map<String, Any>?
    get() = current.get()?.takeIf { it.first === this }?.second
