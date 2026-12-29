package com.kineticafeel.shortdrama.pushintegration

import android.content.Context
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.data.CurrencyFormatter
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import net.corekit.core.controller.ChannelUserController

import com.kineticafeel.push.CashOutMarketingData
import com.kineticafeel.push.CashOutMarketingDataProvider
import com.kineticafeel.shortdrama.config.MoneyConfigLoader

/** Adapts App-owned attribution, language and ordinary withdrawal amounts for the push module. */
internal class CashOutMarketingDataSource(context: Context) : CashOutMarketingDataProvider {
    private val appContext = context.applicationContext

    override fun snapshot(): CashOutMarketingData {
        val language = appContext.currentAppLanguage()
        val tiers = cashOutMarketingTiers(WithdrawConfigManager.load(appContext, language).tiers)
        val market = AppMarket.current()
        return CashOutMarketingData(
            moneyEnabled = MoneyConfigLoader.load(appContext),
            paid = DramaContentChannelController.currentChannel() == ChannelUserController.UserChannelType.PAID,
            localeTag = language.tag,
            firstAmount = tiers.getOrNull(0)?.let { cashOutMarketingAmount(it, market) },
            secondAmount = tiers.getOrNull(1)?.let { cashOutMarketingAmount(it, market) },
        )
    }
}

/** Configured ordinary tiers, independent of current visibility, lottery or withdrawal history. */
internal fun cashOutMarketingTiers(tiers: List<WithdrawTier>): List<WithdrawTier> =
    tiers.filterNot { it.isSpecial }.sortedBy { it.amount }.take(2)

internal fun cashOutMarketingAmount(tier: WithdrawTier, market: AppMarket): String =
    CurrencyFormatter(market).formatTierAmount(tier)
