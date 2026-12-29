package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import com.kineticafeel.shortdrama.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.corekit.core.log.CoreLogger
import kotlin.math.roundToLong

/**
 * 提现记录状态。[wire] 为落库 / 后续上报用的稳定标识，不随 UI 语言变化；展示文案由 UI 解析。
 */
enum class WithdrawalStatus(val wire: String) {
    /** 待审核（本地记录 / 接口返回后初始态）。 */
    PENDING("pending"),

    /** 已到账。 */
    CREDITED("credited"),

    /** 服务端确认失败。 */
    FAILED("failed");

    companion object {
        fun fromWire(value: String?): WithdrawalStatus =
            entries.firstOrNull { it.wire == value } ?: PENDING
    }
}

/** 一条提现记录：amount 为 USD 基准金额，originalAmount 为提交时的本币金额。 */
data class WithdrawalRecord(
    val id: Long,
    val amount: Double,
    val method: String,
    val account: String,
    val serverRecordNo: String?,
    val status: WithdrawalStatus,
    val createdAtMillis: Long,
    val tierId: String? = null,
    val originalCurrencyCode: String? = null,
    val originalAmount: Double? = null,
    val failureReason: String? = null,
    val nameMismatchRefunded: Boolean = false,
)

/**
 * 提现请求成功后的结算意图，实际扣款在 Room 事务内读取并记录。
 *
 * @property deductAdRevenue 是否同时扣除本次真实出款消耗的广告收益。
 * @property resetWatchProgress 是否推进已用观看进度的基线。
 * @property namedApiPayout 是否为具备姓名更正流程的实名 API 出款。
 * @property consumedLotteryWatchThreshold 消费的抽奖观看门槛，0 表示豁免，null 代表未使用权益。
 */
data class WithdrawalSettlement(
    val deductAdRevenue: Boolean,
    val resetWatchProgress: Boolean,
    val namedApiPayout: Boolean,
    val consumedLotteryWatchThreshold: Int? = null,
)

/** Require both channel and currency before accepting a name-failure refund snapshot. */
internal fun supportsNameMismatchRefund(method: String, currency: String?): Boolean =
    (method == "PIX" && currency == "BRL") ||
        (method in setOf("DANA", "OVO", "ShopeePay") && currency == "IDR")

internal enum class DevWithdrawalRefundResult {
    REFUNDED, NO_SNAPSHOT, ALREADY_REFUNDED, ALREADY_CREDITED, DISABLED, FAILED,
}

/**
 * 提现记录的本地读写入口（Room 持久化）。
 *
 * 当前所有提现（特殊档位走接口成功、或仅本地记录）统一落一条记录，作为提现记录页的数据源；
 * 订单金额按分保存。现金余额、实际扣款和退款快照使用 USD 微单位，保留兑换留下的尾数。
 */
class WithdrawalRepository internal constructor(
    private val dao: EconomyDao,
    private val lotteryStore: LotteryStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val settlementMutex = Mutex()

    /** Explicit dev-tools action only. Simulates a name failure locally; never calls the payout API. */
    internal suspend fun devRefundLatestSnapshot(): DevWithdrawalRefundResult {
        if (!BuildConfig.SHOW_LOG) return DevWithdrawalRefundResult.DISABLED
        return withContext(NonCancellable + ioDispatcher) {
            settlementMutex.withLock {
                val order = dao.getLatestBrazilRefundSnapshot()
                    ?: return@withLock DevWithdrawalRefundResult.NO_SNAPSHOT
                if (order.nameMismatchRefunded) {
                    restoreRefundedLotteryBenefit(order)
                    return@withLock DevWithdrawalRefundResult.ALREADY_REFUNDED
                }
                if (order.status == WithdrawalStatus.CREDITED.wire) {
                    return@withLock DevWithdrawalRefundResult.ALREADY_CREDITED
                }
                dao.applyPayoutResult(order.id, payoutStatus = 3,
                    reason = "DEV_TOOLS: PAYEE_NAME_DOES_NOT_MATCH", allowNameMismatchRefund = true)
                val refunded = dao.getWithdrawal(order.id)?.takeIf { it.nameMismatchRefunded }
                    ?: return@withLock DevWithdrawalRefundResult.FAILED
                logRefund(refunded, "dev")
                restoreRefundedLotteryBenefit(refunded)
                DevWithdrawalRefundResult.REFUNDED
            }
        }
    }

    /** Only the Brazil and Indonesia records screens opt into refunds; ordinary status updates cannot grant one. */
    suspend fun applyPayoutResult(
        id: Long, payoutStatus: Int, reason: String?, allowNameMismatchRefund: Boolean = false,
    ) =
        withContext(NonCancellable + ioDispatcher) {
            settlementMutex.withLock {
                val wasRefunded = BuildConfig.SHOW_LOG && dao.getWithdrawal(id)?.nameMismatchRefunded == true
                dao.applyPayoutResult(id, payoutStatus, reason, allowNameMismatchRefund)
                val saved = if (allowNameMismatchRefund || BuildConfig.SHOW_LOG) dao.getWithdrawal(id) else null
                if (saved?.nameMismatchRefunded == true) {
                    if (!wasRefunded) logRefund(saved, "payout_status")
                    if (allowNameMismatchRefund) restoreRefundedLotteryBenefit(saved)
                }
                CoreLogger.d("Withdraw: payout result id=$id payoutStatus=$payoutStatus status=${saved?.status} refunded=${saved?.nameMismatchRefunded}")
            }
        }

    /** Called on entering Brazil or Indonesia records: finish an already confirmed refund after a process restart. */
    suspend fun recoverConfirmedNameMismatchRefunds() = withContext(ioDispatcher) {
        settlementMutex.withLock { recoverConfirmedNameMismatchRefundsLocked() }
    }

    private suspend fun recoverConfirmedNameMismatchRefundsLocked() {
        if (lotteryStore == null) return
        dao.getRefundedWithdrawalsWithLotteryBenefit().forEach { restoreRefundedLotteryBenefit(it) }
    }

    private fun restoreRefundedLotteryBenefit(order: WithdrawalRecordEntity) {
        val store = lotteryStore ?: return
        val threshold = order.consumedLotteryWatchThreshold ?: return
        store.refundForWithdrawal(order.id, threshold)
    }

    private suspend fun logRefund(order: WithdrawalRecordEntity, source: String) {
        if (!BuildConfig.SHOW_LOG) return
        CoreLogger.d("Withdraw: credit committed id=withdrawal_refund:${order.id} source=$source " +
            "delta=+${order.debitedBalanceMicros} unit=USD_MICROS balanceAfter=${dao.getBalanceMicros()} " +
            "adRevenueMicros=+${order.debitedAdRevenueMicros} restoredEpisodes=${order.consumedWatchEpisodes}")
    }

    /** 全部提现记录，按申请时间倒序。 */
    fun observeRecords(): Flow<List<WithdrawalRecord>> =
        dao.observeWithdrawals().map { list -> list.map { it.toModel() } }

    /** 需要去服务端同步状态的待处理记录。 */
    suspend fun pendingServerRecords(): List<WithdrawalRecord> =
        dao.getServerWithdrawalsByStatus(WithdrawalStatus.PENDING.wire).map { it.toModel() }

    /** 更新本地提现记录状态。 */
    suspend fun updateStatus(id: Long, status: WithdrawalStatus, failureReason: String? = null) {
        dao.updateWithdrawalStatus(id = id, status = status.wire,
            failureReason = failureReason?.takeIf { status == WithdrawalStatus.FAILED })
    }

    /**
     * 记录一条提现申请，返回新记录 id。
     *
     * @param amount   USD 基准金额
     * @param originalCurrencyCode 提交时的币种（如 IDR / BRL / USD），旧调用可为空
     * @param originalAmount 提交时的本币金额，不随语言、汇率或档位配置变化
     * @param tierId   提现档位稳定 id；旧调用可为空
     * @param method   收款方式
     * @param account  收款账户
     * @param serverRecordNo 服务端记录号；普通本地记录为空
     * @param status   初始状态（默认待审核）
     * @param nowMillis 申请时间（epoch millis）
     * @param settlement 提交后的结算意图；与记录同一事务扣减并保存快照。null 仅录入记录，不追溯旧单。
     */
    suspend fun record(
        amount: Double,
        tierId: String? = null,
        method: String,
        account: String,
        serverRecordNo: String? = null,
        status: WithdrawalStatus = WithdrawalStatus.PENDING,
        nowMillis: Long,
        originalCurrencyCode: String? = null,
        originalAmount: Double? = null,
        settlement: WithdrawalSettlement? = null,
        settlementKey: String? = null,
        marketKey: String? = null,
    ): Long {
        val record = WithdrawalRecordEntity(
            tierId = tierId?.takeIf { it.isNotBlank() },
            originalCurrencyCode = originalCurrencyCode,
            originalAmountCents = originalAmount?.let { (it * 100).roundToLong() },
            amountCents = (amount * 100).roundToLong().coerceAtLeast(0),
            method = method,
            account = account,
            serverRecordNo = serverRecordNo?.takeIf { it.isNotBlank() },
            status = status.wire,
            createdAtMillis = nowMillis,
            nameMismatchRefundEligible = settlement?.namedApiPayout == true &&
                settlement.deductAdRevenue && supportsNameMismatchRefund(method, originalCurrencyCode) &&
                !serverRecordNo.isNullOrBlank(),
            consumedLotteryWatchThreshold = settlement?.consumedLotteryWatchThreshold,
            settlementKey = settlementKey,
            marketKey = marketKey,
        )
        if (settlement == null) return dao.insertWithdrawal(record)
        return withContext(NonCancellable + ioDispatcher) {
            settlementMutex.withLock {
                val replay = BuildConfig.SHOW_LOG && settlementKey?.let { dao.getWithdrawalBySettlementKey(it) } != null
                val id = dao.settleWithdrawal(
                    record = record,
                    requestedAdRevenueMicros = if (settlement.deductAdRevenue) {
                        (amount * 1_000_000).roundToLong()
                    } else 0,
                    resetWatchProgress = settlement.resetWatchProgress,
                )
                val saved = dao.getWithdrawal(id)
                if (BuildConfig.SHOW_LOG && saved != null) {
                    if (replay) {
                        CoreLogger.d("Withdraw: settlement replay id=withdrawal:$id")
                    } else {
                        CoreLogger.d("Withdraw: settlement committed id=withdrawal:$id market=$marketKey " +
                            "delta=-${saved.debitedBalanceMicros} unit=USD_MICROS balanceAfter=${dao.getBalanceMicros()} " +
                            "adRevenueMicros=-${saved.debitedAdRevenueMicros} consumedEpisodes=${saved.consumedWatchEpisodes}")
                    }
                }
                if (saved?.consumedLotteryWatchThreshold != null) lotteryStore?.consumeForWithdrawal(id)
                id
            }
        }
    }

    private fun WithdrawalRecordEntity.toModel() = WithdrawalRecord(
        id = id,
        tierId = tierId,
        originalCurrencyCode = originalCurrencyCode,
        originalAmount = originalAmountCents?.div(100.0),
        amount = amountCents / 100.0,
        method = method,
        account = account,
        serverRecordNo = serverRecordNo,
        status = WithdrawalStatus.fromWire(status),
        failureReason = failureReason,
        nameMismatchRefunded = nameMismatchRefunded,
        createdAtMillis = createdAtMillis,
    )

    companion object {
        @Volatile
        private var instance: WithdrawalRepository? = null

        fun get(context: Context): WithdrawalRepository =
            instance ?: synchronized(this) {
                instance ?: WithdrawalRepository(EconomyDatabase.get(context).economyDao(), LotteryStore.get(context))
                    .also { instance = it }
            }
    }
}
