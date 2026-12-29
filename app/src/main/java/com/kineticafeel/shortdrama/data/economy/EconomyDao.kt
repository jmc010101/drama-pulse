package com.kineticafeel.shortdrama.data.economy

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

internal const val WATCH_ADS_WITHDRAW_EPISODES = "watch_ads_withdraw_episodes"

private const val WITHDRAW_WATCH_PROGRESS_QUERY = """
    SELECT COALESCE((SELECT SUM(MAX(count, 0)) FROM task_counter
        WHERE taskId IN ('${TaskProgressRepository.TASK_TOTAL_DRAMA}', '$WATCH_ADS_WITHDRAW_EPISODES')), 0) AS total,
        COALESCE((SELECT watchBaselineCount FROM withdraw_state WHERE id = 0), 0) AS baseline
"""

data class WithdrawWatchProgress(val total: Int, val baseline: Int) {
    val eligibleEpisodes: Int get() = (total - baseline).coerceAtLeast(0)
}

/** balance / task_counter / check_in 三表的读写入口。 */
@Dao
interface EconomyDao : RewardLedgerDao {

    /* ------------------------------- balance ------------------------------- */

    @Query("SELECT amountMicros FROM balance WHERE id = 0")
    suspend fun getBalanceMicros(): Long?

    @Query("SELECT amountMicros FROM balance WHERE id = 0")
    fun observeBalanceMicros(): Flow<Long?>

    @Upsert
    suspend fun upsertBalance(balance: BalanceEntity)

    /** 原子累加余额（USD 微单位）。返回累加后的最新值；行不存在时按 [seedMicros] 播种后再加。 */
    @androidx.room.Transaction
    suspend fun addBalanceMicros(delta: Long, seedMicros: Long): Long {
        val current = getBalanceMicros() ?: seedMicros.also { upsertBalance(BalanceEntity(amountMicros = it)) }
        val next = Math.addExact(current, delta).coerceAtLeast(0)
        upsertBalance(BalanceEntity(amountMicros = next))
        return next
    }

    /** 确保 balance 行存在（首次进入时按 [seedMicros] 播种），返回当前值。 */
    @androidx.room.Transaction
    suspend fun ensureSeeded(seedMicros: Long): Long {
        val current = getBalanceMicros()
        if (current != null) return current
        upsertBalance(BalanceEntity(amountMicros = seedMicros))
        return seedMicros
    }

    /* ----------------------------- task_counter ---------------------------- */

    @Query("SELECT * FROM episode_watch WHERE dramaId = :dramaId AND episodeIndex = :episodeIndex")
    suspend fun episodeWatch(dramaId: String, episodeIndex: Int): EpisodeWatchEntity?

    @Upsert
    suspend fun upsertEpisodeWatch(watch: EpisodeWatchEntity)

    /** 达标标记及增量入库时，一并插入唯一的事件待发快照。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaybackReport(report: PlaybackReportEntity)

    /** 埋点待发队列，可在启动时恢复。 */
    @Query("SELECT * FROM playback_report WHERE analyticsPending = 1 OR firebasePending = 1 ORDER BY createdAtMillis, id")
    fun observePendingPlaybackAnalytics(): Flow<List<PlaybackReportEntity>>

    /** 公共埋点已分发后更新埋点状态，保留独立的旧风控状态。 */
    @Query("UPDATE playback_report SET analyticsPending = :thinkingPending, firebasePending = :firebasePending WHERE id = :id")
    suspend fun updatePlaybackAnalytics(id: String, thinkingPending: Boolean, firebasePending: Boolean)

    /** 旧风控投递只读取需要提交 CONTENT_COMPLETE 的事件。 */
    @Query("SELECT * FROM playback_report WHERE payoutPending = 1 ORDER BY createdAtMillis, id LIMIT 1")
    suspend fun nextPlaybackPayout(): PlaybackReportEntity?

    /** 保存旧提现队列发送前标记与限流重试状态。 */
    @Query("UPDATE playback_report SET payoutRetryCount = :retryCount, payoutNextAttemptAtMillis = :nextAttemptAtMillis, payoutInFlight = :inFlight WHERE id = :id")
    suspend fun updatePlaybackPayout(id: String, retryCount: Int, nextAttemptAtMillis: Long, inFlight: Boolean)

    /** 完成或放弃旧风控投递后，埋点仍可独立恢复。 */
    @Query("UPDATE playback_report SET payoutPending = 0 WHERE id = :id")
    suspend fun markPlaybackPayoutHandled(id: String)

    /** 双方投递均已处理的记录可以删除，剧集达标标记另行保存。 */
    @Query("DELETE FROM playback_report WHERE id = :id AND analyticsPending = 0 AND firebasePending = 0 AND payoutPending = 0")
    suspend fun deleteHandledPlaybackReport(id: String)

    @Query("SELECT * FROM task_counter WHERE taskId = :taskId")
    suspend fun getTaskCounter(taskId: String): TaskCounterEntity?

    @Query("SELECT * FROM task_counter")
    fun observeTaskCounters(): Flow<List<TaskCounterEntity>>

    @Upsert
    suspend fun upsertTaskCounter(counter: TaskCounterEntity)

    /* ------------------------------ check_in ------------------------------- */

    @Query("SELECT * FROM check_in WHERE id = 0")
    suspend fun getCheckIn(): CheckInEntity?

    @Query("SELECT * FROM check_in WHERE id = 0")
    fun observeCheckIn(): Flow<CheckInEntity?>

    @Upsert
    suspend fun upsertCheckIn(checkIn: CheckInEntity)

    /* ------------------------------ ad_revenue ----------------------------- */

    @Query("SELECT amountMicros FROM ad_revenue WHERE id = 0")
    suspend fun getAdRevenueMicros(): Long?

    @Query("SELECT amountMicros FROM ad_revenue WHERE id = 0")
    fun observeAdRevenueMicros(): Flow<Long?>

    @Upsert
    suspend fun upsertAdRevenue(revenue: AdRevenueEntity)

    /** 原子累加广告收益（micros，1e-6 货币单位）。返回累加后的最新值；行不存在时按 0 播种后再加。 */
    @androidx.room.Transaction
    suspend fun addAdRevenueMicros(delta: Long): Long {
        val current = getAdRevenueMicros() ?: 0L.also { upsertAdRevenue(AdRevenueEntity(amountMicros = it)) }
        val next = Math.addExact(current, delta).coerceAtLeast(0)
        upsertAdRevenue(AdRevenueEntity(amountMicros = next))
        return next
    }

    /* --------------------------- withdraw_state ---------------------------- */

    @Query("SELECT watchBaselineCount FROM withdraw_state WHERE id = 0")
    suspend fun getWatchBaselineCount(): Int?

    @Upsert
    suspend fun upsertWithdrawState(state: WithdrawStateEntity)

    @Query(WITHDRAW_WATCH_PROGRESS_QUERY)
    suspend fun getWithdrawWatchProgress(): WithdrawWatchProgress

    @Query(WITHDRAW_WATCH_PROGRESS_QUERY)
    fun observeWithdrawWatchProgress(): Flow<WithdrawWatchProgress>

    /* ------------------------ withdraw_watch_cycle ------------------------ */

    @Query("SELECT * FROM withdraw_watch_cycle WHERE tierId = :tierId")
    suspend fun getWithdrawWatchCycle(tierId: String): WithdrawWatchCycleEntity?

    @Query("SELECT * FROM withdraw_watch_cycle")
    suspend fun getWithdrawWatchCycles(): List<WithdrawWatchCycleEntity>

    @Upsert
    suspend fun upsertWithdrawWatchCycle(cycle: WithdrawWatchCycleEntity)

    @Query("DELETE FROM withdraw_watch_cycle WHERE tierId = :tierId")
    suspend fun deleteWithdrawWatchCycle(tierId: String)

    /**
     * 签到落库与「之后某日签到」观看循环收尾在同一 Room 事务中完成。
     * 只处理严格早于本次签到日创建的 pending；同日先签到后观看达标不能消费该签到。
     */
    @androidx.room.Transaction
    suspend fun upsertCheckInAndCompleteWithdrawWatchCycles(checkIn: CheckInEntity) {
        upsertCheckIn(checkIn)
        val eligible = getWithdrawWatchCycles()
            .filter { checkIn.lastCheckInEpochDay > it.waitingSinceEpochDay }
        if (eligible.any { it.resetWatchProgressOnCheckIn }) {
            val total = getWithdrawWatchProgress().total
            upsertWithdrawState(WithdrawStateEntity(watchBaselineCount = total))
        }
        eligible.forEach { deleteWithdrawWatchCycle(it.tierId) }
    }

    /* --------------------------- withdrawal_record ------------------------- */
    @androidx.room.Insert
    suspend fun insertWithdrawal(record: WithdrawalRecordEntity): Long

    @Query("SELECT * FROM withdrawal_record ORDER BY createdAtMillis DESC")
    fun observeWithdrawals(): Flow<List<WithdrawalRecordEntity>>

    @Query(
        """
        SELECT * FROM withdrawal_record
        WHERE serverRecordNo IS NOT NULL AND serverRecordNo != '' AND status = :status
        ORDER BY createdAtMillis DESC
        """
    )
    suspend fun getServerWithdrawalsByStatus(status: String): List<WithdrawalRecordEntity>

    @Query("UPDATE withdrawal_record SET status = :status, failureReason = :failureReason WHERE id = :id")
    suspend fun updateWithdrawalStatus(id: Long, status: String, failureReason: String?)

    @Query("SELECT * FROM withdrawal_record WHERE id = :id")
    suspend fun getWithdrawal(id: Long): WithdrawalRecordEntity?

    @Query("""
        SELECT * FROM withdrawal_record
        WHERE nameMismatchRefundEligible = 1 AND method = 'PIX' AND originalCurrencyCode = 'BRL'
          AND serverRecordNo IS NOT NULL AND serverRecordNo != ''
        ORDER BY id DESC LIMIT 1
    """)
    suspend fun getLatestBrazilRefundSnapshot(): WithdrawalRecordEntity?

    @Query("SELECT * FROM withdrawal_record WHERE nameMismatchRefunded = 1 AND nameMismatchRefundEligible = 1 AND consumedLotteryWatchThreshold IS NOT NULL ORDER BY id")
    suspend fun getRefundedWithdrawalsWithLotteryBenefit(): List<WithdrawalRecordEntity>

    @Query("UPDATE withdrawal_record SET nameMismatchRefunded = 1 WHERE id = :id AND nameMismatchRefunded = 0")
    suspend fun markNameMismatchRefunded(id: Long): Int

    /** 同一结算键重复提交时返回原订单。余额扣减、提现记录和流水共用一个事务。 */
    @androidx.room.Transaction
    suspend fun settleWithdrawal(
        record: WithdrawalRecordEntity,
        requestedAdRevenueMicros: Long,
        resetWatchProgress: Boolean,
    ): Long {
        val balanceBefore = getBalanceMicros() ?: BalanceStore.SEED_MICROS
        val revenueBefore = getAdRevenueMicros() ?: 0L
        record.settlementKey?.let { getWithdrawalBySettlementKey(it)?.let { existing -> return existing.id } }
        val balanceDebit = Math.multiplyExact(record.amountCents, USD_MICROS_PER_CENT)
            .coerceIn(0, balanceBefore.coerceAtLeast(0))
        val revenueDebit = requestedAdRevenueMicros.coerceIn(0, revenueBefore.coerceAtLeast(0))
        val progress = getWithdrawWatchProgress()
        val consumedEpisodes = if (resetWatchProgress) progress.eligibleEpisodes else 0
        upsertBalance(BalanceEntity(amountMicros = balanceBefore - balanceDebit))
        if (requestedAdRevenueMicros > 0) {
            upsertAdRevenue(AdRevenueEntity(amountMicros = revenueBefore - revenueDebit))
        }
        if (resetWatchProgress) upsertWithdrawState(WithdrawStateEntity(watchBaselineCount = progress.total))
        val id = insertWithdrawal(record.copy(
            debitedBalanceMicros = balanceDebit,
            debitedAdRevenueMicros = revenueDebit,
            consumedWatchEpisodes = consumedEpisodes,
        ))
        if (balanceDebit > 0) insertEntry(record.balanceEntry(id, -balanceDebit, "withdrawal", record.createdAtMillis))
        return id
    }

    @Query("SELECT * FROM withdrawal_record WHERE settlementKey = :key")
    suspend fun getWithdrawalBySettlementKey(key: String): WithdrawalRecordEntity?

    /** 按原订单快照返还现金、广告收益和剧集进度。退款标记和流水共用事务，防止重复回调叠加。 */
    @androidx.room.Transaction
    suspend fun applyPayoutResult(
        id: Long, payoutStatus: Int, reason: String?, allowNameMismatchRefund: Boolean = false,
        atMillis: Long = System.currentTimeMillis(),
    ) {
        val record = getWithdrawal(id) ?: return
        // A refund is terminal locally. Never resurrect its quota consumption from a stale response.
        if (record.nameMismatchRefunded) return
        val status = when (payoutStatus) {
            0, 1, 10 -> WithdrawalStatus.PENDING
            2 -> WithdrawalStatus.CREDITED
            3, 4, 5 -> WithdrawalStatus.FAILED
            else -> return
        }
        val eligible = allowNameMismatchRefund && payoutStatus == 3 &&
            (reason?.contains("PAYEE_NAME_DOES_NOT_MATCH", ignoreCase = true) == true ||
                reason?.contains("invalid name", ignoreCase = true) == true) &&
            record.nameMismatchRefundEligible && supportsNameMismatchRefund(record.method, record.originalCurrencyCode) &&
            !record.serverRecordNo.isNullOrBlank()
        // Reject an inconsistent name-failure refund for an already paid order, without changing
        // ordinary status transitions for other results, legacy records or other markets.
        if (eligible && record.status == WithdrawalStatus.CREDITED.wire) return
        val failureReason = if (payoutStatus == 3) reason ?: record.failureReason else null
        updateWithdrawalStatus(id, status.wire, failureReason)
        if (!eligible || markNameMismatchRefunded(id) != 1) return
        addBalanceMicros(record.debitedBalanceMicros, BalanceStore.SEED_MICROS)
        if (record.debitedBalanceMicros > 0) {
            insertEntry(record.balanceEntry(id, record.debitedBalanceMicros, "withdrawal_refund", atMillis))
        }
        addAdRevenueMicros(record.debitedAdRevenueMicros)
        if (record.consumedWatchEpisodes > 0) {
            // Return only this order's consumed progress, preserving viewing and withdrawals made since.
            val baseline = getWatchBaselineCount() ?: 0
            upsertWithdrawState(WithdrawStateEntity(
                watchBaselineCount = (baseline - record.consumedWatchEpisodes).coerceAtLeast(0),
            ))
        }
    }
}

/** 提现流水按实际扣回的 USD 微单位结算，原币参考金额与该订单一起冻结。 */
private fun WithdrawalRecordEntity.balanceEntry(
    orderId: Long,
    delta: Long,
    source: String,
    timestamp: Long,
): RewardEntryEntity {
    val local = originalAmountCents?.takeIf { amountCents > 0 }?.let {
        java.math.BigDecimal.valueOf(it, 2).multiply(java.math.BigDecimal.valueOf(delta))
            .divide(java.math.BigDecimal.valueOf(Math.multiplyExact(amountCents, USD_MICROS_PER_CENT)), 6, java.math.RoundingMode.HALF_UP)
    } ?: usdAmount(delta)
    return RewardEntryEntity("$source:$orderId", "CASH", delta, local.toPlainString(),
        originalCurrencyCode ?: "USD", source, timestamp, market = marketKey)
}
