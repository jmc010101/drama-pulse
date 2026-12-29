package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import androidx.room.withTransaction
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.AppMarket
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.map
import net.corekit.core.log.CoreLogger

internal const val WATCH_ADS_SOURCE = "watch_ads_earn_cash"
private const val COIN = "COIN"
private const val CASH = "CASH"
internal const val USD_MICROS_PER_CENT = 10_000L

internal fun usdMicros(amount: BigDecimal): Long = amount.movePointRight(6).setScale(0, RoundingMode.HALF_UP).longValueExact()
internal fun usdAmount(micros: Long): BigDecimal = BigDecimal.valueOf(micros, 6)
internal fun localCashEntry(id: String, source: String, localAmount: BigDecimal, market: AppMarket,
                            atMillis: Long, periodId: String? = null): RewardEntryEntity {
    val micros = localAmount.movePointRight(6).divide(BigDecimal.valueOf(market.fallbackUsdRate), 0, RoundingMode.HALF_UP).longValueExact()
    return RewardEntryEntity(id, "CASH", micros, localAmount.toPlainString(), market.currencyCode, source, atMillis,
        market = market.key, periodId = periodId)
}
internal fun rewardBusinessDay(atMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate().toEpochDay()

internal interface RewardTransaction {
    suspend fun <T> run(block: suspend () -> T): T
}

/**
 * 事务提交后的到账回执。
 *
 * @property entry 本次变化对应的流水。
 * @property balanceAfter 同一次事务得出的余额，使用流水资产的账本单位。
 */
internal data class RewardReceipt(val entry: RewardEntryEntity, val balanceAfter: Long)

internal data class WatchAdsClaim(val businessDay: Long, val slot: Int, val amount: Long) {
    val grantId: String get() = "$WATCH_ADS_SOURCE:$businessDay:$slot"
}

/**
 * 开始兑换时固定下来的计算参数。
 *
 * @property market 发起兑换的业务市场。
 * @property currency 本币代码，用于现金流水的交易快照。
 * @property usdRate 每美元换算的本币金额。
 * @property minimumCoins 配置中的起兑金币数。
 * @property step 实际扣减金币必须整除的步长。
 * @property ecpm 该市场美元每千次广告价值。
 * @property shareRatio 分给用户的比例。
 * @property availableSpinLimit 兑换可发放资格的日限额，活动未开放时为 0。
 */
internal data class ExchangeTerms(
    val market: String,
    val currency: String,
    val usdRate: BigDecimal,
    val minimumCoins: Long,
    val step: Long,
    val ecpm: BigDecimal,
    val shareRatio: BigDecimal,
    val availableSpinLimit: Int,
) {
    // 门槛不是步长整数倍时，向上对齐到第一笔实际可兑换的数量。
    val effectiveMinimum: Long get() = Math.multiplyExact((minimumCoins - 1) / step + 1, step)
    fun convertibleCoins(coins: Long): Long = coins / step * step
    fun cashMicros(coins: Long): BigDecimal = BigDecimal.valueOf(convertibleCoins(coins)).multiply(ecpm)
        // 只在 USD 微单位舍去尾数。本币展示仍单独按货币的小数位向下取整。
        .multiply(shareRatio).setScale(0, RoundingMode.DOWN)
}

internal sealed interface WalletExchangeResult {
    data class Blocked(val coinBalance: Long, val minimum: Long) : WalletExchangeResult
    data object MarketChanged : WalletExchangeResult
    data class Success(val cash: RewardEntryEntity, val coinBalanceBefore: Long, val coinsUsed: Long,
                       val cashBalanceAfter: Long, val opportunity: ExchangeSpinOpportunity?,
                       val newlyCommitted: Boolean = true) : WalletExchangeResult
}

internal class RewardWallet(private val dao: EconomyDao, private val transaction: RewardTransaction) {
    val coins = dao.observeCoins().map { it ?: 0L }
    val cashMicros = dao.observeBalanceMicros().map { it ?: 0L }
    val entries = dao.observeRewardEntries()
    fun opportunities(day: Long) = dao.observeSpinOpportunities(day)

    fun watchAdsClaimedCount(day: Long): kotlinx.coroutines.flow.Flow<Int?> =
        dao.observeGrantCount(WATCH_ADS_SOURCE, day)

    suspend fun prepareWatchAdsClaim(day: Long, schedule: List<Long>, requestedSlot: Int? = null): WatchAdsClaim? {
        val next = dao.countGrants(WATCH_ADS_SOURCE, day) + 1
        if (requestedSlot != null && requestedSlot != next) return null
        return schedule.getOrNull(next - 1)?.let { WatchAdsClaim(day, next, it) }
    }

    /** 插屏成功才可入账。会话 ID 仅用于关联广告数据，可能晚于结算到达。 */
    suspend fun grantWatchAdsCoins(
        claim: WatchAdsClaim, market: AppMarket, now: Long, interstitialShown: Boolean, adSessionId: String? = null,
    ): RewardReceipt? = transaction.run {
        if (!interstitialShown || dao.countGrants(WATCH_ADS_SOURCE, claim.businessDay) != claim.slot - 1) {
            return@run null
        }
        val receipt = credit(coinEntry(claim.grantId, claim.amount, WATCH_ADS_SOURCE, now, market, claim.businessDay)
            .copy(adSessionId = adSessionId)) ?: return@run null
        // 基础金币和提现集数同一事务提交。提现集数独立于每日金币位和累计看剧任务。
        val counter = dao.getTaskCounter(WATCH_ADS_WITHDRAW_EPISODES) ?: TaskCounterEntity(WATCH_ADS_WITHDRAW_EPISODES)
        dao.upsertTaskCounter(counter.copy(count = Math.addExact(counter.count, 1)))
        receipt
    }

    suspend fun getEntry(id: String) = dao.entry(id)
    suspend fun <T> atomic(block: suspend () -> T): T = transaction.run(block)

    /** 仅供开发工具调整金币余额，不创建金币流水。 */
    suspend fun devAdjustCoins(delta: Long) = transaction.run {
        val current = dao.getCoins() ?: 0L
        dao.upsertCoins(CoinBalanceEntity(coins = Math.addExact(current, delta).coerceAtLeast(0L)))
    }

    /** 幂等键和余额写在同一事务；调用方可把业务进度放在外层 Room 事务一起提交。 */
    suspend fun credit(entry: RewardEntryEntity, isActive: () -> Boolean = { true }): RewardReceipt? = transaction.run {
        require(entry.amount > 0)
        if (dao.entry(entry.id) != null) {
            CoreLogger.d("Rewards: credit blocked id=${entry.id} reason=duplicate")
            return@run null
        }
        if (!isActive()) {
            CoreLogger.d("Rewards: credit blocked id=${entry.id} reason=gate_changed")
            return@run null
        }
        val after = when (entry.asset) {
            COIN -> Math.addExact(dao.getCoins() ?: 0L, entry.amount).also {
                dao.upsertCoins(CoinBalanceEntity(coins = it))
            }
            CASH -> dao.addBalanceMicros(entry.amount, 0)
            else -> error("Unknown reward asset ${entry.asset}")
        }
        dao.insertEntry(entry)
        RewardReceipt(entry, after)
    }

    suspend fun double(
        baseId: String, now: Long, impressionSessionId: String? = null, isActive: () -> Boolean = { true },
    ): RewardReceipt? = transaction.run {
        val base = dao.entry(baseId)?.takeIf { it.asset == COIN && it.doubleEligible && it.baseGrantId == null }
            ?: return@run null
        if (!isActive()) return@run null
        // 追加使用原始流水金额，远端调价不影响已经到账的奖励。
        credit(base.copy(id = "$baseId:double", createdAtMillis = now, baseGrantId = baseId, doubleEligible = false,
            adSessionId = if (base.source == WATCH_ADS_SOURCE) impressionSessionId else base.adSessionId), isActive)
    }

    suspend fun grantPrivilegeShortfall(id: String, target: BigDecimal, now: Long, market: AppMarket): RewardReceipt? =
        transaction.run {
            // 保留原有整美元补差。以事务里的最新现金余额计算，避免和兑换或提现抢写余额。
            val balance = usdAmount(dao.getBalanceMicros() ?: 0L)
            val grant = (target - balance).setScale(0, RoundingMode.CEILING)
            if (grant.signum() <= 0) return@run null
            val local = grant.multiply(BigDecimal.valueOf(market.fallbackUsdRate))
            credit(RewardEntryEntity(id, CASH, usdMicros(grant), local.toPlainString(), market.currencyCode,
                "uninstall_privilege", now, market = market.key))
        }

    suspend fun exchange(
        id: String,
        terms: ExchangeTerms,
        marketCurrent: () -> Boolean,
        spinEnabled: () -> Boolean,
        checkSpinTime: suspend () -> Boolean,
        nowMillis: () -> Long = System::currentTimeMillis,
    ): WalletExchangeResult {
        // null means a spin may be issued. Leave the transaction before waiting on remote time.
        exchangeInTransaction(id, terms, marketCurrent, spinEnabled, nowMillis, spinTimeVerified = null)?.let {
            return it
        }
        val spinTimeVerified = checkSpinTime()
        if (!spinTimeVerified) {
            CoreLogger.d("Rewards: spin qualification blocked exchangeId=$id market=${terms.market} reason=time_unverified")
        }
        return checkNotNull(exchangeInTransaction(id, terms, marketCurrent, spinEnabled, nowMillis, spinTimeVerified))
    }

    private suspend fun exchangeInTransaction(
        id: String,
        terms: ExchangeTerms,
        marketCurrent: () -> Boolean,
        spinEnabled: () -> Boolean,
        nowMillis: () -> Long,
        spinTimeVerified: Boolean?,
    ): WalletExchangeResult? = transaction.run {
        val cashId = "$id:cash"
        val coinsId = "$id:coins"
        val balance = dao.getCoins() ?: 0L
        val previousCash = dao.entry(cashId)
        if (!marketCurrent()) return@run WalletExchangeResult.MarketChanged
        if (previousCash != null) {
            CoreLogger.d("Rewards: exchange replay exchangeId=$id")
            val coinsUsed = -checkNotNull(dao.entry(coinsId)).amount
            return@run WalletExchangeResult.Success(previousCash, balance + coinsUsed, coinsUsed,
                dao.getBalanceMicros() ?: 0L, dao.spinOpportunity(id), newlyCommitted = false)
        }
        val used = terms.convertibleCoins(balance)
        if (used < terms.minimumCoins) return@run WalletExchangeResult.Blocked(balance, terms.effectiveMinimum)
        val now = nowMillis()
        val day = rewardBusinessDay(now)
        val opportunity = if (spinTimeVerified != false && terms.availableSpinLimit > 0 && spinEnabled()) {
            val issued = dao.countSpinOpportunities(day)
            CoreLogger.d("Rewards: spin eligibility exchangeId=$id market=${terms.market} day=$day " +
                "issued=$issued limit=${terms.availableSpinLimit}")
            when {
                issued >= terms.availableSpinLimit || !spinEnabled() -> null
                spinTimeVerified == null -> return@run null
                else -> ExchangeSpinOpportunity(id, day, terms.market, terms.currency, terms.usdRate.toPlainString(), now)
            }
        } else null
        if (!marketCurrent()) return@run WalletExchangeResult.MarketChanged
        val micros = terms.cashMicros(used).longValueExact()
        check(micros > 0) { "Exchange credit rounds below a micro" }
        val cash = RewardEntryEntity(cashId, CASH, micros,
            localAmount = usdAmount(micros).multiply(terms.usdRate).toPlainString(), currency = terms.currency,
            source = "coin_exchange", createdAtMillis = now, market = terms.market, exchangeId = id, businessDay = day)
        // 兑换本金、两条流水和当日资格同成同败，关弹窗不影响结算。
        dao.upsertCoins(CoinBalanceEntity(coins = balance - used))
        dao.insertEntry(RewardEntryEntity(coinsId, COIN, -used, source = "coin_exchange", createdAtMillis = now,
            market = terms.market, exchangeId = id, businessDay = day))
        val credited = checkNotNull(credit(cash))
        opportunity?.let { dao.upsertSpinOpportunity(it) }
        WalletExchangeResult.Success(cash, balance, used, credited.balanceAfter, opportunity)
    }

    suspend fun completeSpin(exchangeId: String, market: String, day: Long, now: Long,
                             localPrize: BigDecimal, isActive: () -> Boolean = { true }): RewardReceipt? = transaction.run {
        val shot = dao.spinOpportunity(exchangeId)?.takeIf { !it.used && it.market == market && it.businessDay == day }
            ?: return@run null
        if (!isActive()) return@run null
        val id = "$exchangeId:spin"
        val micros = localPrize.movePointRight(6).divide(shot.usdRate.toBigDecimal(), 0, RoundingMode.HALF_UP).longValueExact()
        val receipt = credit(RewardEntryEntity(id, CASH, micros, localPrize.toPlainString(), shot.currency,
            "lottery", now, market = market, exchangeId = exchangeId, spinId = id, businessDay = day), isActive) ?: return@run null
        dao.upsertSpinOpportunity(shot.copy(used = true))
        receipt
    }

    /** 在外层事务提交后上报实际增量。双倍单独上报，展示时再按基础 ID 合计。 */
    fun report(receipt: RewardReceipt, withAd: Boolean?, source: String? = null, poolMultiplier: BigDecimal? = null,
               actionId: String? = null) {
        val entry = receipt.entry
        logCredit(receipt, withAd)
        val localAmount = entry.localAmount?.toBigDecimalOrNull() ?: usdAmount(entry.amount)
        val localBalance = if (entry.amount == 0L) BigDecimal.ZERO else usdAmount(receipt.balanceAfter)
            .multiply(localAmount).divide(usdAmount(entry.amount), 6, RoundingMode.HALF_UP)
        ReelPerksAnalytics.walletEvent("reward_claim", mapOf(
            "reward_source" to entry.source,
            "currency" to entry.currency,
            "amount" to if (entry.asset == COIN) entry.amount else localAmount.toDouble(),
            "balance_after" to if (entry.asset == COIN) receipt.balanceAfter else localBalance.toDouble(),
            "with_ad" to withAd, "task_id" to entry.taskId, "task_target_count" to entry.taskTarget,
            "grant_id" to entry.id, "claim_stage" to if (entry.baseGrantId == null) "base" else "double_bonus",
            "base_grant_id" to entry.baseGrantId, "source" to source, "spin_id" to entry.spinId,
            "exchange_id" to entry.exchangeId,
            "activity_period_id" to entry.periodId, "pool_multiplier" to poolMultiplier?.toDouble(),
            "ad_session_id" to entry.adSessionId, "action_id" to actionId,
        ))
    }

    private fun logCredit(receipt: RewardReceipt, withAd: Boolean? = null) {
        val entry = receipt.entry
        val unit = if (entry.asset == COIN) COIN else "USD_MICROS"
        CoreLogger.d("Rewards: credit committed id=${entry.id} source=${entry.source} delta=+${entry.amount} unit=$unit " +
            "balanceAfter=${receipt.balanceAfter} currency=${entry.currency} market=${entry.market} withAd=$withAd")
    }

    companion object {
        @Volatile private var instance: RewardWallet? = null

        fun get(context: Context): RewardWallet = instance ?: synchronized(this) {
            instance ?: EconomyDatabase.get(context).let { database ->
                RewardWallet(database.economyDao(), object : RewardTransaction {
                    override suspend fun <T> run(block: suspend () -> T): T = database.withTransaction { block() }
                })
            }.also { instance = it }
        }
    }
}
