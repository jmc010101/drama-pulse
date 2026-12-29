package com.kineticafeel.shortdrama.analytics

/** 进入提现页的曝光快照；档位数组为带币种的页面文案，余额为本币数值，广告收益仍为 USD。 */
internal data class WithdrawTierViewEvent(
    val visibleAmount: List<String>,
    val balance: Double,
    val adRevenueBalance: Double,
    val todayUsedCount: Int,
) {
    fun values(): Map<String, Any> = mapOf(
        "visible_amount" to visibleAmount,
        "balance" to balance,
        "ad_revenue_balance" to adRevenueBalance,
        "today_used_count" to todayUsedCount,
    )
}
