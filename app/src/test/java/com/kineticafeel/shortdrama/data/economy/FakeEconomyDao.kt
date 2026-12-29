package com.kineticafeel.shortdrama.data.economy

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 纯内存 [EconomyDao]（单元测试用）。只实现抽象的 getter/setter；
 * 带 `@Transaction` 的默认方法（addBalanceMicros / addAdRevenueMicros / ensureSeeded）由接口继承，
 * 因此 clamp ≥0、播种等真实业务逻辑会被照常执行、一并测到。
 */
class FakeEconomyDao : EconomyDao {
    private val episodeWatches = mutableMapOf<Pair<String, Int>, EpisodeWatchEntity>()
    override suspend fun episodeWatch(dramaId: String, episodeIndex: Int) = episodeWatches[dramaId to episodeIndex]
    override suspend fun upsertEpisodeWatch(watch: EpisodeWatchEntity) {
        episodeWatches[watch.dramaId to watch.episodeIndex] = watch
    }

    private val reports = MutableStateFlow<List<PlaybackReportEntity>>(emptyList())
    val playbackReports get() = reports.value
    override suspend fun insertPlaybackReport(report: PlaybackReportEntity) {
        if (reports.value.none { it.id == report.id }) reports.value += report
    }
    override fun observePendingPlaybackAnalytics() = reports.map { rows -> rows.filter { it.thinkingPending || it.firebasePending } }
    override suspend fun updatePlaybackAnalytics(id: String, thinkingPending: Boolean, firebasePending: Boolean) =
        changePlaybackReport(id) { it.copy(thinkingPending = thinkingPending, firebasePending = firebasePending) }
    override suspend fun nextPlaybackPayout() = reports.value.firstOrNull { it.payoutPending }
    override suspend fun updatePlaybackPayout(id: String, retryCount: Int, nextAttemptAtMillis: Long, inFlight: Boolean) =
        changePlaybackReport(id) { it.copy(payoutRetryCount = retryCount, payoutNextAttemptAtMillis = nextAttemptAtMillis, payoutInFlight = inFlight) }
    override suspend fun markPlaybackPayoutHandled(id: String) = changePlaybackReport(id) { it.copy(payoutPending = false) }
    override suspend fun deleteHandledPlaybackReport(id: String) {
        reports.value = reports.value.filterNot { it.id == id && !it.thinkingPending && !it.firebasePending && !it.payoutPending }
    }
    private fun changePlaybackReport(id: String, change: (PlaybackReportEntity) -> PlaybackReportEntity) {
        reports.value = reports.value.map { if (it.id == id) change(it) else it }
    }


    private val balance = MutableStateFlow<Long?>(null)
    private val adRevenue = MutableStateFlow<Long?>(null)
    private val counters = MutableStateFlow<List<TaskCounterEntity>>(emptyList())
    private val checkIn = MutableStateFlow<CheckInEntity?>(null)
    private val watchBaseline = MutableStateFlow<Int?>(null)
    private val watchCycles = linkedMapOf<String, WithdrawWatchCycleEntity>()
    private val withdrawals = MutableStateFlow<List<WithdrawalRecordEntity>>(emptyList())
    private var withdrawalAutoId = 0L

    /* balance */
    override suspend fun getBalanceMicros(): Long? = balance.value
    suspend fun getBalanceCents(): Long? = balance.value?.div(USD_MICROS_PER_CENT)
    override fun observeBalanceMicros(): Flow<Long?> = balance
    override suspend fun upsertBalance(balance: BalanceEntity) { this.balance.value = balance.amountMicros }

    private val coins = MutableStateFlow<Long?>(null)
    private val entries = MutableStateFlow<List<RewardEntryEntity>>(emptyList())
    private val spins = MutableStateFlow<List<ExchangeSpinOpportunity>>(emptyList())
    private val chestStates = mutableMapOf<Long, ChestClaimState>()

    override suspend fun getCoins(): Long? = coins.value
    override fun observeCoins(): Flow<Long?> = coins
    override suspend fun upsertCoins(balance: CoinBalanceEntity) { coins.value = balance.coins }
    override suspend fun insertEntry(entry: RewardEntryEntity) {
        check(entry(entry.id) == null)
        entries.value = entries.value + entry
    }
    override suspend fun entry(id: String) = entries.value.firstOrNull { it.id == id }
    override fun observeRewardEntries(): Flow<List<RewardEntryEntity>> = entries
    override fun observeGrantCount(source: String, businessDay: Long): Flow<Int> = entries.map { rows ->
        rows.count { it.source == source && it.businessDay == businessDay && it.baseGrantId == null }
    }
    override suspend fun countGrants(source: String, businessDay: Long) =
        entries.value.count { it.source == source && it.businessDay == businessDay && it.baseGrantId == null }
    override suspend fun upsertSpinOpportunity(opportunity: ExchangeSpinOpportunity) {
        spins.value = spins.value.filterNot { it.exchangeId == opportunity.exchangeId } + opportunity
    }
    override suspend fun spinOpportunity(exchangeId: String) = spins.value.firstOrNull { it.exchangeId == exchangeId }
    override fun observeSpinOpportunities(day: Long): Flow<List<ExchangeSpinOpportunity>> =
        kotlinx.coroutines.flow.flow { spins.collect { emit(it.filter { shot -> shot.businessDay == day }) } }
    override suspend fun countSpinOpportunities(day: Long) = spins.value.count { it.businessDay == day }
    override suspend fun chestState(day: Long) = chestStates[day]
    override suspend fun upsertChestState(state: ChestClaimState) { chestStates[state.businessDay] = state }
    private val ring = MutableStateFlow<WatchRingState?>(null)
    override suspend fun watchRing() = ring.value
    override fun observeWatchRing(): Flow<WatchRingState?> = ring
    override suspend fun upsertWatchRing(state: WatchRingState) { ring.value = state }

    /* task_counter */
    override suspend fun getTaskCounter(taskId: String): TaskCounterEntity? =
        counters.value.firstOrNull { it.taskId == taskId }
    override fun observeTaskCounters(): Flow<List<TaskCounterEntity>> = counters
    override suspend fun upsertTaskCounter(counter: TaskCounterEntity) {
        counters.value = counters.value.filterNot { it.taskId == counter.taskId } + counter
    }

    /* check_in */
    override suspend fun getCheckIn(): CheckInEntity? = checkIn.value
    override fun observeCheckIn(): Flow<CheckInEntity?> = checkIn
    override suspend fun upsertCheckIn(checkIn: CheckInEntity) { this.checkIn.value = checkIn }

    /* ad_revenue */
    override suspend fun getAdRevenueMicros(): Long? = adRevenue.value
    override fun observeAdRevenueMicros(): Flow<Long?> = adRevenue
    override suspend fun upsertAdRevenue(revenue: AdRevenueEntity) { adRevenue.value = revenue.amountMicros }

    /* withdraw_state */
    override suspend fun getWatchBaselineCount(): Int? = watchBaseline.value
    override suspend fun upsertWithdrawState(state: WithdrawStateEntity) {
        watchBaseline.value = state.watchBaselineCount
    }
    override suspend fun getWithdrawWatchProgress(): WithdrawWatchProgress = observeWithdrawWatchProgress().first()
    override fun observeWithdrawWatchProgress(): Flow<WithdrawWatchProgress> = combine(counters, watchBaseline) { rows, baseline ->
        val total = rows.filter { it.taskId == TaskProgressRepository.TASK_TOTAL_DRAMA || it.taskId == WATCH_ADS_WITHDRAW_EPISODES }
            .sumOf { it.count.coerceAtLeast(0) }
        WithdrawWatchProgress(total, baseline ?: 0)
    }

    /* withdraw_watch_cycle */
    override suspend fun getWithdrawWatchCycle(tierId: String): WithdrawWatchCycleEntity? =
        watchCycles[tierId]
    override suspend fun getWithdrawWatchCycles(): List<WithdrawWatchCycleEntity> =
        watchCycles.values.toList()
    override suspend fun upsertWithdrawWatchCycle(cycle: WithdrawWatchCycleEntity) {
        watchCycles[cycle.tierId] = cycle
    }
    override suspend fun deleteWithdrawWatchCycle(tierId: String) {
        watchCycles.remove(tierId)
    }

    /* withdrawal_record */
    override suspend fun insertWithdrawal(record: WithdrawalRecordEntity): Long {
        val id = ++withdrawalAutoId
        withdrawals.value = (withdrawals.value + record.copy(id = id))
            .sortedByDescending { it.createdAtMillis }
        return id
    }
    override fun observeWithdrawals(): Flow<List<WithdrawalRecordEntity>> = withdrawals
    override suspend fun getWithdrawal(id: Long): WithdrawalRecordEntity? = withdrawals.value.firstOrNull { it.id == id }
    override suspend fun getWithdrawalBySettlementKey(key: String) = withdrawals.value.firstOrNull { it.settlementKey == key }
    override suspend fun getLatestBrazilRefundSnapshot(): WithdrawalRecordEntity? =
        withdrawals.value.filter {
            it.nameMismatchRefundEligible && it.method == "PIX" && it.originalCurrencyCode == "BRL" &&
                !it.serverRecordNo.isNullOrBlank()
        }.maxByOrNull { it.id }
    override suspend fun getRefundedWithdrawalsWithLotteryBenefit(): List<WithdrawalRecordEntity> =
        withdrawals.value.filter { it.nameMismatchRefunded && it.nameMismatchRefundEligible && it.consumedLotteryWatchThreshold != null }.sortedBy { it.id }
    override suspend fun markNameMismatchRefunded(id: Long): Int {
        val record = getWithdrawal(id) ?: return 0
        if (record.nameMismatchRefunded) return 0
        withdrawals.value = withdrawals.value.map { if (it.id == id) it.copy(nameMismatchRefunded = true) else it }
        return 1
    }
    override suspend fun getServerWithdrawalsByStatus(status: String): List<WithdrawalRecordEntity> =
        withdrawals.value.filter { !it.serverRecordNo.isNullOrBlank() && it.status == status }

    override suspend fun updateWithdrawalStatus(id: Long, status: String, failureReason: String?) {
        withdrawals.value = withdrawals.value.map { record ->
            if (record.id == id) record.copy(status = status, failureReason = failureReason) else record
        }
    }
}
