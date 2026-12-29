package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.data.economy.WithdrawalRepository
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.corekit.core.log.CoreLogger

/** 列表批量同步；用户打开巴西或印尼订单详情时，单独查询最新状态及失败原因。 */
class WithdrawRecordsController(
    private val repository: WithdrawalRepository,
    private val payoutGateway: WithdrawPayoutGateway,
    private val allowNameMismatchRefund: Boolean = false,
    private val belongsToCurrentMarket: (WithdrawalRecord) -> Boolean = { true },
) {
    private val refreshMutex = Mutex()

    suspend fun refreshRecord(record: WithdrawalRecord) = refreshMutex.withLock {
        if (allowNameMismatchRefund) repository.recoverConfirmedNameMismatchRefunds()
        if (!belongsToCurrentMarket(record)) return@withLock
        val recordNo = record.serverRecordNo?.takeIf { it.isNotBlank() } ?: return@withLock
        try {
            val response = payoutGateway.check(recordNo) ?: return@withLock
            repository.applyPayoutResult(record.id, response.status, response.reason, allowNameMismatchRefund)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            CoreLogger.w("$LOG: record check failed error=${error.message}")
        }
    }

    suspend fun refreshPendingRecords() {
        // 同一页面正在同步时合并重复触发，避免重复翻页请求。
        if (!refreshMutex.tryLock()) return
        try {
            if (allowNameMismatchRefund) repository.recoverConfirmedNameMismatchRefunds()
            syncPendingPages()
        } finally {
            refreshMutex.unlock()
        }
    }

    private suspend fun syncPendingPages() {
        val pendingByRecordNo = repository.pendingServerRecords()
            .filter(belongsToCurrentMarket)
            .mapNotNull { record ->
                record.serverRecordNo?.takeIf { it.isNotBlank() }?.let { it to record }
            }
            .toMap().toMutableMap()
        if (pendingByRecordNo.isEmpty()) return

        var offset = FIRST_PAGE_OFFSET
        val seenRecordNos = mutableSetOf<String>()
        while (pendingByRecordNo.isNotEmpty()) {
            val remoteRecords = try {
                payoutGateway.records(offset = offset)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 包括 429：结束本轮，保留已同步结果及尚未查到的本地状态，不自动重试。
                CoreLogger.w("$LOG: records sync failed offset=$offset error=${error.message}")
                return
            }
            var foundNewRecord = false
            for (remote in remoteRecords) {
                if (seenRecordNos.add(remote.recordNo)) foundNewRecord = true
                // 查到即完成本轮核对，服务端仍处理中也不需要继续为它翻页。
                val local = pendingByRecordNo.remove(remote.recordNo) ?: continue
                val status = remote.status.toWithdrawalStatus() ?: continue
                repository.applyPayoutResult(local.id, remote.status, remote.reason, allowNameMismatchRefund)
                CoreLogger.d("$LOG: recordNo=${remote.recordNo} updated status=$status")
            }
            if (remoteRecords.size < PAGE_SIZE || !foundNewRecord) return
            offset += PAGE_SIZE
        }
    }

    private fun Int.toWithdrawalStatus(): WithdrawalStatus? =
        when (this) {
            PAYOUT_STATUS_SUCCESS -> WithdrawalStatus.CREDITED
            PAYOUT_STATUS_FAILED,
            PAYOUT_STATUS_REJECTED,
            PAYOUT_STATUS_BOUNCEBACK,
            -> WithdrawalStatus.FAILED
            else -> null
        }

    private companion object {
        private const val LOG = "WithdrawRecords"
        private const val PAYOUT_STATUS_SUCCESS = 2
        private const val PAYOUT_STATUS_FAILED = 3
        private const val PAYOUT_STATUS_REJECTED = 4
        private const val PAYOUT_STATUS_BOUNCEBACK = 5
        private const val FIRST_PAGE_OFFSET = 0
        private const val PAGE_SIZE = MultiCountryPayoutController.MAX_RECORDS_LIMIT
    }
}
