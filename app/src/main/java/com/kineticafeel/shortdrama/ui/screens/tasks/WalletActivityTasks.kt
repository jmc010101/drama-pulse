package com.kineticafeel.shortdrama.ui.screens.tasks

import com.kineticafeel.shortdrama.config.CoinEconomyConfig
import com.kineticafeel.shortdrama.data.economy.CashPoolStatus
import com.kineticafeel.shortdrama.data.economy.ExchangeSpinOpportunity
import java.math.BigDecimal
import java.math.RoundingMode

internal data class SpinTaskAvailability(val available: Int, val limit: Int)

internal data class WalletActivityTasks(
    val pool: CashPoolStatus?,
    val spin: SpinTaskAvailability?,
    val showInteractiveAd: Boolean,
)

/** 任务-B 的三张活动卡分别根据生效开关和市场判断，历史进度不会开启已关闭的活动。 */
internal fun walletActivityTasks(
    config: CoinEconomyConfig?,
    market: String,
    day: Long,
    opportunities: List<ExchangeSpinOpportunity>,
    period: CashPoolStatus?,
): WalletActivityTasks {
    val pool = period?.takeIf { config?.cashPool?.poolAmount(market) != null }
    val spin = config?.spin?.takeIf { it.prizes(market) != null }?.let {
        SpinTaskAvailability(opportunities.count { shot -> shot.market == market && shot.businessDay == day && !shot.used },
            it.dailyLimit)
    }
    return WalletActivityTasks(pool, spin, showInteractiveAd = config?.interactiveAd?.ecpm(market) != null)
}

/** 加入之前，入口按当日展示人数预览人均分成。 */
internal fun CashPoolStatus.entryPrize(currencyDecimals: Int): BigDecimal = finalPrize ?: if (joined) {
    expectedPrize
} else {
    poolAmount.divide(participants.toBigDecimal(), currencyDecimals, RoundingMode.DOWN)
}
