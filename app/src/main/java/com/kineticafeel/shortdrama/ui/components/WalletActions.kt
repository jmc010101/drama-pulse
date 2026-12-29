package com.kineticafeel.shortdrama.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CoinEconomyConfig
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.ExchangeSpinPrize
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.ExchangeSpinOpportunity
import com.kineticafeel.shortdrama.data.economy.ExchangeTerms
import com.kineticafeel.shortdrama.data.economy.RewardReceipt
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.economy.WalletExchangeResult
import com.kineticafeel.shortdrama.data.economy.rewardBusinessDay
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.network.RewardTimeDebugSwitches
import com.kineticafeel.shortdrama.ui.network.RewardTimeGate
import com.kineticafeel.shortdrama.ui.network.hasAccurateRemoteTime
import com.kineticafeel.shortdrama.ui.pip.findActivity
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.corekit.core.log.CoreLogger

internal fun CoinEconomyConfig.exchangeTerms(market: AppMarket) = ExchangeTerms(
    market.key, market.currencyCode, BigDecimal.valueOf(market.fallbackUsdRate), exchange.minimumCoins, exchange.step,
    exchange.ecpm(market.key), exchange.shareRatio, if (spin.prizes(market.key) != null) spin.dailyLimit else 0,
)

@Stable
internal class WalletActions(
    private val context: Context,
    private val activity: FragmentActivity?,
    private val scope: CoroutineScope,
    private val wallet: RewardWallet,
    private val rewards: RewardClaimFlowController,
    private val timeGate: RewardTimeGate,
) {
    data class SpinState(
        val opportunity: ExchangeSpinOpportunity,
        val prizes: List<ExchangeSpinPrize>,
        val limit: Int,
        val winningIndex: Int? = null,
        val receipt: RewardReceipt? = null,
    )

    var spin by mutableStateOf<SpinState?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun exchange(market: AppMarket, source: String, language: String) {
        if (busy || rewards.busy || rewards.dialog != null) return
        val config = CoinEconomyConfigManager.current() ?: return
        val terms = config.exchangeTerms(market)
        val id = UUID.randomUUID().toString()
        execute("exchangeId=$id") {
            CoreLogger.d("Rewards: exchange requested exchangeId=$id, market=${market.key}, " +
                "minimum=${terms.effectiveMinimum}, step=${terms.step}, ecpm=${terms.ecpm}, share=${terms.shareRatio}")
            fun reportResult(report: () -> Unit) {
                scope.launch(Dispatchers.IO) {
                    ReelPerksAnalytics.walletEvent("coin_exchange_click", mapOf("exchange_id" to id, "source" to source))
                    report()
                }
            }
            val result = try {
                // 汇率与额度取点击时快照。发资格前再确认当前市场与活动开关。
                wallet.exchange(
                    id = id,
                    terms = terms,
                    marketCurrent = { AppMarket.current().key == market.key },
                    spinEnabled = { spinEnabled(market) },
                    checkSpinTime = {
                        try {
                            !RewardTimeDebugSwitches.isRemoteTimeCheckEnabled(context) ||
                                context.applicationContext.hasAccurateRemoteTime()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            CoreLogger.w("Rewards: exchange spin time check failed exchangeId=$id", error)
                            false
                        }
                    },
                )
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                reportResult {
                    ReelPerksAnalytics.walletEvent("coin_exchange_result", mapOf("exchange_id" to id, "result" to "fail"))
                }
                throw error
            }
            when (result) {
                WalletExchangeResult.MarketChanged ->
                    CoreLogger.d("Rewards: exchange blocked exchangeId=$id market=${market.key} reason=market_changed")
                is WalletExchangeResult.Blocked -> {
                    CoreLogger.d("Rewards: exchange blocked exchangeId=$id, coins=${result.coinBalance}, minimum=${result.minimum}")
                    toast(R.string.reward_exchange_insufficient, coinCount(result.minimum - result.coinBalance, language))
                    reportResult {
                        ReelPerksAnalytics.walletEvent("coin_exchange_result", mapOf(
                            "exchange_id" to id, "result" to "blocked", "coin_balance_before" to result.coinBalance,
                            "min_coins_required" to terms.effectiveMinimum,
                        ))
                    }
                }
                is WalletExchangeResult.Success -> {
                    val receipt = RewardReceipt(result.cash, result.cashBalanceAfter)
                    rewards.present(receipt) {
                        result.opportunity?.let { if (canUse(it, market)) openSpin(market, it.exchangeId) }
                    }
                    reportResult {
                        ReelPerksAnalytics.walletEvent("coin_exchange_result", mapOf(
                            "exchange_id" to id, "result" to "success", "coin_balance_before" to result.coinBalanceBefore,
                            "min_coins_required" to terms.effectiveMinimum, "coins_used" to result.coinsUsed,
                            "cash_amount" to result.cash.localAmount?.toDouble(), "currency" to terms.currency,
                            "exchange_ecpm" to terms.ecpm.toDouble(), "user_share_ratio" to terms.shareRatio.toDouble(),
                        ))
                        if (result.newlyCommitted) {
                            CoreLogger.d("Rewards: debit committed id=$id:coins exchangeId=$id delta=-${result.coinsUsed} unit=COIN " +
                                "balanceAfter=${result.coinBalanceBefore - result.coinsUsed} opportunity=${result.opportunity != null}")
                            wallet.report(receipt, withAd = false)
                            if (result.opportunity != null) {
                                ReelPerksAnalytics.walletEvent("exchange_spin_opportunity_grant", mapOf("exchange_id" to id))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun spinEnabled(market: AppMarket): Boolean = AppMarket.current().key == market.key &&
        CoinEconomyConfigManager.current()?.spin?.prizes(market.key) != null

    private fun canUse(shot: ExchangeSpinOpportunity, market: AppMarket): Boolean =
        !shot.used && shot.market == market.key && shot.businessDay == rewardBusinessDay(System.currentTimeMillis()) &&
            spinEnabled(market)

    fun openSpin(market: AppMarket, exchangeId: String? = null) {
        if (busy || spin != null) return
        execute("exchangeId=$exchangeId") {
            if (!spinEnabled(market)) {
                CoreLogger.d("Rewards: spin entry blocked exchangeId=$exchangeId market=${market.key} reason=activity_unavailable")
                return@execute
            }
            val today = wallet.opportunities(rewardBusinessDay(System.currentTimeMillis())).first()
            val config = CoinEconomyConfigManager.current()?.spin ?: return@execute
            val prizes = config.prizes(market.key) ?: return@execute
            val opportunity = today.firstOrNull { canUse(it, market) && (exchangeId == null || it.exchangeId == exchangeId) }
            if (opportunity == null) {
                toast(if (today.size >= config.dailyLimit) R.string.reward_spin_limit else R.string.reward_spin_none)
                CoreLogger.d("Rewards: spin blocked exchangeId=$exchangeId, market=${market.key}, issued=${today.size}")
            } else {
                spin = SpinState(opportunity, prizes, config.dailyLimit)
            }
        }
    }

    fun startSpin(market: AppMarket) {
        val current = spin ?: return
        if (busy || current.receipt != null) return
        val id = current.opportunity.exchangeId
        if (!canUse(current.opportunity, market)) {
            CoreLogger.d("Rewards: spin blocked exchangeId=$id market=${market.key} reason=opportunity_or_activity_unavailable")
            return
        }
        val rules = CoinEconomyConfigManager.current()?.spin ?: return
        val prizes = rules.prizes(market.key) ?: return
        execute("exchangeId=$id") {
            if (!timeGate.ensureReady() || !canUse(current.opportunity, market)) return@execute
            ReelPerksAnalytics.walletEvent("exchange_spin_ad_click", mapOf("exchange_id" to id))
            val earned = RewardAds.showRewarded(activity, "$id:spin", AdPositions.EXCHANGE_SPIN)
            if (!earned) {
                toast(R.string.reward_claim_error)
                return@execute
            }
            withContext(NonCancellable) {
                // 奖项概率取点击时快照，奖励入账前复核资格日期、市场和活动开关。
                val winner = chooseSpinPrize(prizes, Random.nextDouble())
                val now = System.currentTimeMillis()
                val receipt = wallet.completeSpin(id, market.key, rewardBusinessDay(now), now, prizes[winner].amount) {
                    spinEnabled(market)
                }
                if (receipt == null) {
                    CoreLogger.d("Rewards: spin rejected exchangeId=$id, market=${market.key}, result=unavailable_or_duplicate")
                    return@withContext
                }
                val entry = receipt.entry
                ReelPerksAnalytics.walletEvent("lottery_spin", mapOf(
                    "source" to "coin_exchange", "result" to "win", "prize_amount" to entry.localAmount?.toDouble(),
                    "currency" to entry.currency, "exchange_id" to id, "spin_id" to entry.spinId,
                ))
                wallet.report(receipt, true)
                spin = current.copy(prizes = prizes, limit = rules.dailyLimit, winningIndex = winner, receipt = receipt)
            }
        }
    }

    fun dismissSpin() { if (!busy) spin = null }
    fun spinAnimated() {
        val receipt = spin?.receipt ?: return
        spin = null
        rewards.present(receipt)
    }

    private fun execute(id: String, block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CoreLogger.w("Rewards: wallet action failed $id", error)
                toast(R.string.reward_claim_error)
            } finally {
                busy = false
            }
        }
    }

    private fun toast(resource: Int, vararg args: Any) =
        Toast.makeText(context, context.appLocalizedContext().getString(resource, *args), Toast.LENGTH_SHORT).show()
}

internal fun chooseSpinPrize(prizes: List<ExchangeSpinPrize>, random: Double): Int {
    val total = prizes.fold(BigDecimal.ZERO) { sum, prize -> sum + prize.probability }
    val target = total.multiply(BigDecimal.valueOf(random))
    var cumulative = BigDecimal.ZERO
    return prizes.indexOfFirst { prize ->
        cumulative += prize.probability
        target < cumulative
    }.takeIf { it >= 0 } ?: prizes.indexOfLast { it.probability.signum() > 0 }
}

internal val LocalWalletActions = staticCompositionLocalOf<WalletActions?> { null }

@Composable
internal fun rememberWalletActions(flow: RewardClaimFlowController, timeGate: RewardTimeGate): WalletActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = context.findActivity() as? FragmentActivity
    return remember(context, flow, activity, timeGate) {
        WalletActions(context, activity, scope, RewardWallet.get(context), flow, timeGate)
    }
}

@Composable
internal fun rememberRewardNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    return now
}

@Composable
internal fun WalletSpinHost(controller: WalletActions) {
    val spin = controller.spin ?: return
    val market = LocalCurrencyController.current.market
    val config by CoinEconomyConfigManager.config.collectAsState()
    val now = rememberRewardNow()
    val zone = ZoneId.systemDefault()
    val day = rewardBusinessDay(now, zone)
    val active = market.key == spin.opportunity.market && (controller.busy || spin.opportunity.businessDay == day) &&
        config?.spin?.prizes(market.key) != null
    if (!active && spin.receipt == null) {
        androidx.compose.runtime.LaunchedEffect(spin, active, controller.busy) { controller.dismissSpin() }
        return
    }
    val wallet = RewardWallet.get(LocalContext.current)
    val opportunities by remember(day, wallet) { wallet.opportunities(day) }.collectAsState(emptyList())
    val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val untilReset = ((midnight - now).coerceAtLeast(0) / 1000)
    val reset = String.format(Locale.ROOT, "%02d:%02d:%02d", untilReset / 3600, untilReset / 60 % 60, untilReset % 60)
    val prizeMarket = AppMarket.fromCountry(spin.opportunity.market)
    ExchangeSpinDialog(
        prizes = spin.prizes.map { formatActivityCash(it.amount, prizeMarket, 1_000) },
        maxPrize = formatActivityCash(spin.prizes.maxOf { it.amount }, prizeMarket, 1_000),
        remainingToday = opportunities.count { !it.used && it.market == market.key },
        dailyLimit = spin.limit, resetIn = reset, busy = controller.busy, winningIndex = spin.winningIndex,
        onSpin = { controller.startSpin(market) }, onDismiss = controller::dismissSpin,
        onAnimationFinished = controller::spinAnimated,
    )
}

@Composable
internal fun WalletBalanceSection(source: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val navigator = LocalAppNavigator.current
    val actions = LocalWalletActions.current
    val market = LocalCurrencyController.current.market
    val language = LocalAppLanguage.current.contentTag
    val config by CoinEconomyConfigManager.config.collectAsState()
    val wallet = remember(context) { RewardWallet.get(context) }
    val coins by wallet.coins.collectAsState(0L)
    val cashMicros by wallet.cashMicros.collectAsState(0L)
    val terms = config?.exchangeTerms(market) ?: return
    val estimate = terms.cashMicros(coins).movePointLeft(6).multiply(terms.usdRate)
    WalletBalanceCard(coins, formatCashBalance(cashMicros, market),
        formatWalletCash(estimate, market), terms.effectiveMinimum,
        onExchange = { actions?.exchange(market, source, language) }, onWithdraw = navigator::openWithdraw,
        modifier = modifier, tasksStyle = source == "tasks")
}
