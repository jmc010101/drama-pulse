package com.kineticafeel.shortdrama.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import com.kineticafeel.shortdrama.ad.AdResult
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ad.AdPositions
import com.kineticafeel.shortdrama.ad.requestWalletInterstitial
import com.kineticafeel.shortdrama.ad.showWalletRewarded
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.abbreviatedMoney
import com.kineticafeel.shortdrama.data.economy.RewardEntryEntity
import com.kineticafeel.shortdrama.data.economy.RewardReceipt
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.economy.WATCH_ADS_SOURCE
import java.util.UUID
import net.corekit.metrics.data.AdDisplayAttempt
import net.corekit.metrics.data.AdDisplayTracking
import com.kineticafeel.shortdrama.data.economy.usdAmount
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.pip.findActivity
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import net.corekit.core.log.CoreLogger

enum class RewardAd { INTERSTITIAL, REQUIRED_INTERSTITIAL }

@Stable
internal class RewardClaimFlowController(
    private val context: Context,
    private val activity: FragmentActivity?,
    private val scope: CoroutineScope,
    private val wallet: RewardWallet,
) {
    data class DialogState(val receipt: RewardReceipt, val onDismiss: () -> Unit = {})
    private val pendingReceipts = ArrayDeque<DialogState>()
    var dialog by mutableStateOf<DialogState?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** 先广告、再提交业务事务、最后展示到账结果。失败和频控按奖励来源判定。 */
    fun claim(
        id: String,
        market: AppMarket,
        ad: RewardAd = RewardAd.INTERSTITIAL,
        position: String = AdPositions.REWARD,
        existingInterstitial: Boolean = false,
        report: Boolean = true,
        adAttempt: AdDisplayAttempt? = null,
        onStarted: () -> Unit = {},
        onFinished: () -> Unit = {},
        onDismiss: () -> Unit = {},
        commit: suspend (withAd: Boolean) -> RewardReceipt?,
    ) {
        if (busy || dialog != null) {
            CoreLogger.d("Rewards: claim blocked id=$id reason=receipt_in_progress")
            return
        }
        busy = true
        onStarted()
        scope.launch {
            var waitForDismiss = false
            try {
                CoreLogger.d("Rewards: claim requested id=$id, market=${market.key}, position=$position, mode=$ad")
                val required = ad == RewardAd.REQUIRED_INTERSTITIAL
                val shown = existingInterstitial || RewardAds.showInterstitial(id, position, adAttempt) {
                    requestWalletInterstitial(activity, position, id, required)
                }
                // 普通奖励在无填充或频控时照常入账。宝箱、圆环和看广告赚金币要求插屏成功。
                when {
                    !shown && required -> {
                        CoreLogger.d("Rewards: claim blocked id=$id reason=interstitial_required")
                        toast(R.string.reward_claim_error)
                        return@launch
                    }
                    !shown -> CoreLogger.d("Rewards: base claim proceeding id=$id withAd=false")
                    existingInterstitial -> CoreLogger.d("Rewards: ad reused id=$id position=${AdPositions.EPISODE}")
                }
                withContext(NonCancellable) {
                    if (AppMarket.current().key != market.key) {
                        CoreLogger.d("Rewards: claim blocked id=$id, reason=market_changed")
                        return@withContext
                    }
                    val receipt = commit(shown)
                    if (receipt != null) {
                        if (report) wallet.report(receipt, shown, actionId = adAttempt?.actionId)
                        waitForDismiss = true
                        present(receipt) {
                            onDismiss()
                            onFinished()
                        }
                    } else {
                        CoreLogger.d("Rewards: no claim committed id=$id")
                        if (adAttempt != null) toast(R.string.reward_claim_error)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CoreLogger.w("Rewards: claim failed id=$id", error)
                toast(R.string.reward_claim_error)
            } finally {
                busy = false
                if (!waitForDismiss) onFinished()
                showNextReceipt()
            }
        }
    }

    fun present(receipt: RewardReceipt, onDismiss: () -> Unit = {}) {
        val state = DialogState(receipt, onDismiss)
        if (dialog == null) dialog = state else pendingReceipts.addLast(state)
    }

    private fun showNextReceipt() {
        if (!busy && dialog == null) dialog = pendingReceipts.removeFirstOrNull()
    }

    fun dismiss() {
        if (busy) return
        val state = dialog ?: return
        dialog = null
        state.onDismiss()
        showNextReceipt()
    }

    fun double(entry: RewardEntryEntity, source: String) {
        if (busy || !canDouble(entry, AppMarket.current())) return
        busy = true
        val market = AppMarket.current().key
        scope.launch {
            try {
                if (wallet.getEntry("${entry.id}:double") != null) {
                    CoreLogger.d("Rewards: double blocked baseGrantId=${entry.id}, reason=already_claimed")
                    return@launch
                }
                if (!canDouble(entry, AppMarket.current()) || AppMarket.current().key != market) {
                    CoreLogger.d("Rewards: double blocked baseGrantId=${entry.id} reason=gate_or_market_changed")
                    return@launch
                }
                val position = RewardAds.doublePosition(entry.source)
                val attempt = if (entry.source == WATCH_ADS_SOURCE) {
                    AdDisplayAttempt(position, UUID.randomUUID().toString())
                } else null
                val click = mutableMapOf("base_grant_id" to entry.id, "source" to source)
                if (attempt != null) {
                    click["reward_source"] = WATCH_ADS_SOURCE
                    click["action_id"] = attempt.actionId
                }
                ReelPerksAnalytics.walletEvent("reward_double_click", click)
                CoreLogger.d("Rewards: double requested baseGrantId=${entry.id}, market=$market, source=$source")
                val completed = RewardAds.showRewarded(activity, "${entry.id}:double", position, attempt)
                if (!completed) {
                    toast(R.string.reward_claim_error)
                    return@launch
                }
                withContext(NonCancellable) {
                    val activeMarket = AppMarket.current()
                    val receipt = wallet.double(entry.id, System.currentTimeMillis(), attempt?.impressionSessionId) {
                        activeMarket.key == market && AppMarket.current().key == market && canDouble(entry, activeMarket)
                    }
                    if (receipt == null) {
                        CoreLogger.d("Rewards: double rejected baseGrantId=${entry.id}, market=$market")
                        return@withContext
                    }
                    wallet.report(receipt, withAd = true, source = source, actionId = attempt?.actionId)
                    dialog = DialogState(receipt, dialog?.onDismiss ?: {})
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CoreLogger.w("Rewards: double failed baseGrantId=${entry.id}", error)
                toast(R.string.reward_claim_error)
            } finally {
                busy = false
                showNextReceipt()
            }
        }
    }

    private fun toast(text: Int) = Toast.makeText(context, context.appLocalizedContext().getString(text), Toast.LENGTH_SHORT).show()
}

/** 奖励广告共用同一把锁，多个达标任务不排队连播广告。 */
internal object RewardAds {
    private val lock = Mutex()

    fun doublePosition(rewardSource: String): String =
        if (rewardSource == WATCH_ADS_SOURCE) AdPositions.WATCH_ADS_DOUBLE else AdPositions.COIN_DOUBLE

    suspend fun showInterstitial(
        id: String, position: String, attempt: AdDisplayAttempt?, request: suspend () -> AdResult<Unit>?,
    ): Boolean = showOneAtATime(id, position) {
        val result = if (attempt == null) request() else AdDisplayTracking.track(attempt, request)
        result is AdResult.Success
    }

    suspend fun showRewarded(
        activity: FragmentActivity?, id: String, position: String, attempt: AdDisplayAttempt? = null,
    ): Boolean = showOneAtATime(id, position) {
        if (attempt == null) showWalletRewarded(activity, id, position)
        else AdDisplayTracking.track(attempt) { showWalletRewarded(activity, id, position) }
    }

    private suspend fun showOneAtATime(id: String, position: String, show: suspend () -> Boolean): Boolean {
        if (!lock.tryLock()) {
            CoreLogger.d("WalletAds: id=$id position=$position result=skipped reason=wallet_ad_in_progress")
            return false
        }
        return try { show() } finally { lock.unlock() }
    }
}

internal fun canDouble(entry: RewardEntryEntity, market: AppMarket): Boolean {
    val config = CoinEconomyConfigManager.current() ?: return false
    if (!config.doublingEnabled || !entry.doubleEligible || entry.baseGrantId != null) return false
    return when {
        entry.source == "interactive_ad" -> entry.market == market.key && config.interactiveAd.ecpm(market.key) != null
        entry.periodId != null -> entry.market == market.key && config.cashPool.poolAmount(market.key) != null
        else -> true
    }
}

internal val LocalRewardClaimFlow = staticCompositionLocalOf<RewardClaimFlowController?> { null }

@Composable
internal fun rememberRewardClaimFlowController(): RewardClaimFlowController {
    val context = LocalContext.current
    val activity = context.findActivity() as? FragmentActivity
    val scope = rememberCoroutineScope()
    return remember(context, activity, scope) {
        RewardClaimFlowController(context, activity, scope, RewardWallet.get(context))
    }
}

@Composable
internal fun RewardClaimFlowHost(controller: RewardClaimFlowController) {
    val state = controller.dialog ?: return
    val market = LocalCurrencyController.current.market
    val config by CoinEconomyConfigManager.config.collectAsState()
    val language = LocalAppLanguage.current.contentTag
    val entry = state.receipt.entry
    val coins = entry.asset == "COIN"
    val eligible = config != null && canDouble(entry, market)
    val receiptMarket = entry.market?.let(AppMarket::fromCountry) ?: market
    val amount = if (coins) coinCount(entry.amount, language)
        else formatWalletCash(entry.localAmount?.toBigDecimalOrNull() ?: usdAmount(entry.amount), receiptMarket, entry.currency)
    val balance = if (coins) coinCount(state.receipt.balanceAfter, language)
        else formatCashBalance(state.receipt.balanceAfter, receiptMarket, entry.currency)
    if (!coins) {
        // 兑换本金和转盘奖金都是已入账现金，复用同一张现金回执，关闭后继续各自的流程。
        CashReceiptDialog(amount, balance, onDismiss = controller::dismiss)
        return
    }
    if (entry.source == WATCH_ADS_SOURCE && eligible) {
        WatchAdsDoubleReceiptDialog(
            amount = amount,
            doubleTotal = NumberFormat.getIntegerInstance(Locale.forLanguageTag(language))
                .format(entry.amount.toBigInteger().shiftLeft(1)),
            busy = controller.busy,
            onDismiss = controller::dismiss,
            onDouble = { controller.double(entry, "reward_popup") },
        )
        return
    }
    CoinReceiptDialog(
        amount = amount, balance = balance, onDismiss = controller::dismiss,
        doubleAmount = amount.takeIf { eligible },
        onDouble = if (eligible) ({ controller.double(entry, "reward_popup") }) else null, busy = controller.busy,
    )
}

@Composable
internal fun rememberChestClaim(chest: HomeTreasureChestController): () -> Unit {
    val flow = LocalRewardClaimFlow.current
    val market = LocalCurrencyController.current.market
    return remember(flow, chest, market) {
        { claimChest(flow, chest, market) }
    }
}

internal fun claimChest(flow: RewardClaimFlowController?, chest: HomeTreasureChestController, market: AppMarket) {
    val config = CoinEconomyConfigManager.current() ?: return
    val opportunity = chest.readyOpportunity() ?: return
    // 插屏成功前不进入开箱事务，冷却和当日次数无需补偿，玩家可用原机会重试。
    flow?.claim("box:${opportunity.businessDay}:${opportunity.claimed}", market, RewardAd.REQUIRED_INTERSTITIAL) {
        chest.grantReward(opportunity, config, market)
    }
}

internal fun coinCount(coins: Long, language: String): String =
    NumberFormat.getIntegerInstance(Locale.forLanguageTag(language)).format(coins)

/** 从 USD 微单位精确换算本币，余额展示按币种精度向下取整，账本保留尾数。 */
internal fun formatCashBalance(
    usdMicros: Long,
    market: AppMarket,
    currencyCode: String = market.currencyCode,
): String = formatWalletCash(
    usdAmount(usdMicros).multiply(BigDecimal.valueOf(market.fallbackUsdRate)),
    market,
    currencyCode,
)

internal fun formatWalletCash(
    amount: BigDecimal,
    market: AppMarket,
    currencyCode: String = market.currencyCode,
    compactWhole: Boolean = false,
): String =
    NumberFormat.getCurrencyInstance(Locale.forLanguageTag(market.currencyLocale)).apply {
        currency = Currency.getInstance(currencyCode)
        val decimals = if (currencyCode == market.currencyCode) market.currencyDecimals else currency.defaultFractionDigits.coerceAtLeast(0)
        minimumFractionDigits = if (compactWhole && amount.stripTrailingZeros().scale() <= 0) 0 else decimals
        maximumFractionDigits = decimals
        if (currencyCode == market.currencyCode && this is java.text.DecimalFormat && market.currencySymbol != null) {
            decimalFormatSymbols = decimalFormatSymbols.apply { currencySymbol = market.currencySymbol }
        }
        roundingMode = RoundingMode.DOWN
    }.format(amount)

internal fun formatActivityCash(amount: BigDecimal, market: AppMarket, minimumToAbbreviate: Long): String {
    val abbreviated = if (amount >= BigDecimal.valueOf(minimumToAbbreviate)) {
        abbreviatedMoney(amount.toDouble(), market.currencyCode, market.currencyLocale, market.currencySymbol)
    } else null
    return abbreviated ?: formatWalletCash(amount, market, compactWhole = true)
}
