package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.data.economy.FakeEconomyDao
import com.kineticafeel.shortdrama.data.economy.WithdrawalRepository
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class WithdrawRecordsControllerTest {

    private class FakePayoutGateway(
        private val remoteRecords: List<WithdrawPayoutRemoteRecord> = emptyList(),
        private val recordsFailure: Throwable? = null,
        private val failureOffset: Int = 0,
        private val repeatFirstPage: Boolean = false,
        private val beforeRecords: suspend () -> Unit = {},
        private val checkResult: WithdrawPayoutCheck? = null,
        private val checkFailure: Throwable? = null,
    ) : WithdrawPayoutGateway {
        val recordsOffsets = mutableListOf<Int>()

        override suspend fun submit(
            tierIndex: Int,
            account: PaymentAccount,
        ): WithdrawPayoutRecord? = error("Not used")

        val checkedRecords = mutableListOf<String>()
        override suspend fun check(recordNo: String): WithdrawPayoutCheck? {
            checkedRecords += recordNo
            checkFailure?.let { throw it }
            return checkResult ?: error("Unexpected per-record check")
        }

        override suspend fun records(offset: Int): List<WithdrawPayoutRemoteRecord> {
            recordsOffsets += offset
            beforeRecords()
            if (offset == failureOffset) recordsFailure?.let { throw it }
            return remoteRecords.drop(if (repeatFirstPage) 0 else offset).take(10)
        }
    }

    @Test
    fun refreshPendingRecordsUpdatesTerminalStatusesOnly() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        val successId = repository.record(
            amount = 0.50,
            method = "PIX",
            account = "success",
            serverRecordNo = "success_record",
            nowMillis = 1_000L,
        )
        val failedId = repository.record(
            amount = 1.50,
            method = "PIX",
            account = "failed",
            serverRecordNo = "failed_record",
            nowMillis = 2_000L,
        )
        val processingId = repository.record(
            amount = 2.00,
            method = "PIX",
            account = "processing",
            serverRecordNo = "processing_record",
            nowMillis = 3_000L,
        )
        val rejectedId = repository.record(
            amount = 2.50,
            method = "PIX",
            account = "rejected",
            serverRecordNo = "rejected_record",
            nowMillis = 3_500L,
        )
        val bouncebackId = repository.record(
            amount = 2.75,
            method = "PIX",
            account = "bounceback",
            serverRecordNo = "bounceback_record",
            nowMillis = 3_750L,
        )
        repository.record(
            amount = 3.00,
            method = "PIX",
            account = "local",
            nowMillis = 4_000L,
        )
        repository.record(
            amount = 4.00,
            method = "PIX",
            account = "credited",
            serverRecordNo = "credited_record",
            status = WithdrawalStatus.CREDITED,
            nowMillis = 5_000L,
        )
        val gateway = FakePayoutGateway(
            remoteRecords = listOf(
                WithdrawPayoutRemoteRecord(recordNo = "success_record", status = 2),
                WithdrawPayoutRemoteRecord(recordNo = "failed_record", status = 3),
                WithdrawPayoutRemoteRecord(recordNo = "processing_record", status = 1),
                WithdrawPayoutRemoteRecord(recordNo = "rejected_record", status = 4),
                WithdrawPayoutRemoteRecord(recordNo = "bounceback_record", status = 5),
                // 服务端存在、但本地没有的记录不应被导入或影响本地数据。
                WithdrawPayoutRemoteRecord(recordNo = "remote_only", status = 2),
            )
        )

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        val byId = repository.observeRecords().first().associateBy { it.id }
        assertEquals(WithdrawalStatus.CREDITED, byId.getValue(successId).status)
        assertEquals(WithdrawalStatus.FAILED, byId.getValue(failedId).status)
        assertEquals(WithdrawalStatus.PENDING, byId.getValue(processingId).status)
        assertEquals(WithdrawalStatus.FAILED, byId.getValue(rejectedId).status)
        assertEquals(WithdrawalStatus.FAILED, byId.getValue(bouncebackId).status)
        assertEquals(listOf(0), gateway.recordsOffsets)
    }

    @Test
    fun refreshUsesOnlyOneRecordsRequestForTenPendingRecords() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        val localIds = (1..10).associateWith { index ->
            repository.record(
                amount = index.toDouble(),
                method = "PIX",
                account = "account-$index",
                serverRecordNo = index.toString(),
                nowMillis = index * 1_000L,
            )
        }
        val gateway = FakePayoutGateway(
            remoteRecords = (1..10).map { index ->
                WithdrawPayoutRemoteRecord(recordNo = index.toString(), status = 2)
            },
        )

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        val byId = repository.observeRecords().first().associateBy { it.id }
        localIds.values.forEach { id ->
            assertEquals(WithdrawalStatus.CREDITED, byId.getValue(id).status)
        }
        assertEquals(listOf(0), gateway.recordsOffsets)
    }

    @Test
    fun refreshLeavesPendingRecordsUnchangedWhenRecordsRequestFails() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        val id = repository.record(
            amount = 0.50,
            method = "PIX",
            account = "limited",
            serverRecordNo = "102",
            nowMillis = 2_000L,
        )
        val gateway = FakePayoutGateway(
            recordsFailure = PayoutServiceException(
                httpCode = 429,
                result = null,
                serverMessage = "too many requests",
                message = "Payout HTTP 429",
            ),
        )

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        val record = repository.observeRecords().first().single { it.id == id }
        assertEquals(WithdrawalStatus.PENDING, record.status)
        assertEquals(listOf(0), gateway.recordsOffsets)
    }

    @Test
    fun fifteenPendingRecordsAreSyncedInTwoBatchRequests() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        (1..15).forEach { addPending(repository, it) }
        val gateway = FakePayoutGateway(remoteRecords = remoteRecords(15))

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        assertEquals(listOf(0, 10), gateway.recordsOffsets)
        assertEquals(15, repository.observeRecords().first().count { it.status == WithdrawalStatus.CREDITED })
    }

    @Test
    fun olderPendingRecordIsFoundEvenWhenFirstPageHasNoLocalMatch() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        addPending(repository, 15)
        val gateway = FakePayoutGateway(remoteRecords = remoteRecords(15))

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        assertEquals(listOf(0, 10), gateway.recordsOffsets)
        val local = repository.observeRecords().first()
        assertEquals(1, local.size) // 其他服务端记录不导入本地。
        assertEquals(WithdrawalStatus.CREDITED, local.single().status)
    }

    @Test
    fun matchingPendingStatusesStopPaginationWithoutChangingLocalStatus() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        (1..10).forEach { addPending(repository, it) }
        val gateway = FakePayoutGateway(remoteRecords = remoteRecords(20, status = 10))

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        assertEquals(listOf(0), gateway.recordsOffsets)
        assertEquals(10, repository.pendingServerRecords().size)
    }

    @Test
    fun missingRecordStopsAtShortOrEmptyPage() = runTest {
        for (count in listOf(15, 20)) {
            val repository = WithdrawalRepository(FakeEconomyDao())
            addPending(repository, 99)
            val gateway = FakePayoutGateway(remoteRecords = remoteRecords(count))

            WithdrawRecordsController(repository, gateway).refreshPendingRecords()

            assertEquals(if (count == 15) listOf(0, 10) else listOf(0, 10, 20), gateway.recordsOffsets)
            assertEquals(WithdrawalStatus.PENDING, repository.observeRecords().first().single().status)
        }
    }

    @Test
    fun secondPageRateLimitStopsWithoutRetryAndPreservesFirstPageUpdates() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        (1..15).forEach { addPending(repository, it) }
        val gateway = FakePayoutGateway(
            remoteRecords = remoteRecords(15),
            failureOffset = 10,
            recordsFailure = PayoutServiceException(429, null, "rate limited", "HTTP 429"),
        )

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        assertEquals(listOf(0, 10), gateway.recordsOffsets)
        val local = repository.observeRecords().first()
        assertEquals(10, local.count { it.status == WithdrawalStatus.CREDITED })
        assertEquals(5, local.count { it.status == WithdrawalStatus.PENDING })
    }

    @Test
    fun repeatedServerPageDoesNotLoopForever() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        addPending(repository, 99)
        val gateway = FakePayoutGateway(remoteRecords = remoteRecords(10), repeatFirstPage = true)

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        assertEquals(listOf(0, 10), gateway.recordsOffsets)
    }

    @Test
    fun noPendingServerRecordsSkipsNetwork() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        repository.record(amount = 1.0, method = "PIX", account = "local", nowMillis = 1L)
        val gateway = FakePayoutGateway()

        WithdrawRecordsController(repository, gateway).refreshPendingRecords()

        assertEquals(emptyList<Int>(), gateway.recordsOffsets)
    }

    @Test
    fun cancellationStopsPaginationAndPropagatesToCaller() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        addPending(repository, 15)
        val gateway = FakePayoutGateway(
            remoteRecords = remoteRecords(15),
            failureOffset = 10,
            recordsFailure = CancellationException("Page closed"),
        )
        try {
            WithdrawRecordsController(repository, gateway).refreshPendingRecords()
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            assertEquals(listOf(0, 10), gateway.recordsOffsets)
        }
    }

    @Test
    fun concurrentRefreshDoesNotDuplicateBatchRequests() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        addPending(repository, 1)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val gateway = FakePayoutGateway(
            remoteRecords = remoteRecords(1),
            beforeRecords = { started.complete(Unit); release.await() },
        )
        val controller = WithdrawRecordsController(repository, gateway)
        val firstRefresh = launch { controller.refreshPendingRecords() }
        started.await()
        controller.refreshPendingRecords()
        release.complete(Unit)
        firstRefresh.join()
        assertEquals(listOf(0), gateway.recordsOffsets)
    }

    @Test
    fun batchSyncPersistsMismatchOnlyForStatusThree() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        (1..3).forEach { addPending(repository, it) }
        val gateway = FakePayoutGateway(remoteRecords = listOf(
            WithdrawPayoutRemoteRecord("1", 3, "provider: PAYEE_NAME_DOES_NOT_MATCH"),
            WithdrawPayoutRemoteRecord("2", 4, "PAYEE_NAME_DOES_NOT_MATCH"),
            WithdrawPayoutRemoteRecord("3", 5, "PAYEE_NAME_DOES_NOT_MATCH"),
        ))
        WithdrawRecordsController(repository, gateway).refreshPendingRecords()
        val records = repository.observeRecords().first().associateBy { it.serverRecordNo }
        assertEquals("provider: PAYEE_NAME_DOES_NOT_MATCH", records.getValue("1").failureReason)
        assertEquals(null, records.getValue("2").failureReason)
        assertEquals(null, records.getValue("3").failureReason)
        assertEquals(emptyList<String>(), gateway.checkedRecords)
    }

    @Test
    fun detailCheckUpdatesExistingFailureWithNameMismatchAndPreservesItWhenReasonMissing() = runTest {
        val dao = FakeEconomyDao()
        val repository = WithdrawalRepository(dao)
        addPending(repository, 1)
        val original = repository.observeRecords().first().single()
        repository.updateStatus(original.id, WithdrawalStatus.FAILED)
        val gateway = FakePayoutGateway(checkResult = WithdrawPayoutCheck(3, 0, "PAYEE_NAME_DOES_NOT_MATCH"))
        WithdrawRecordsController(repository, gateway).refreshRecord(original)
        assertEquals(listOf("1"), gateway.checkedRecords)
        assertEquals(emptyList<Int>(), gateway.recordsOffsets)
        assertEquals("PAYEE_NAME_DOES_NOT_MATCH", WithdrawalRepository(dao).observeRecords().first().single().failureReason)
        // Caller may hold a snapshot from before the batch refresh. Do not erase the saved reason.
        WithdrawRecordsController(repository, FakePayoutGateway(checkResult = WithdrawPayoutCheck(3, 0))).refreshRecord(original)
        assertEquals("PAYEE_NAME_DOES_NOT_MATCH", repository.observeRecords().first().single().failureReason)
        WithdrawRecordsController(repository, FakePayoutGateway(checkResult = WithdrawPayoutCheck(1, 0))).refreshRecord(original)
        val processing = repository.observeRecords().first().single()
        assertEquals(WithdrawalStatus.PENDING, processing.status)
        assertEquals(null, processing.failureReason)
        WithdrawRecordsController(repository, FakePayoutGateway(checkResult = WithdrawPayoutCheck(2, 0))).refreshRecord(original)
        val credited = repository.observeRecords().first().single()
        assertEquals(WithdrawalStatus.CREDITED, credited.status)
        assertEquals(null, credited.failureReason)
    }

    @Test
    fun detailCheckFailureDoesNotChangeLocalRecordAndLocalOnlySkipsCheck() = runTest {
        val repository = WithdrawalRepository(FakeEconomyDao())
        addPending(repository, 1)
        val original = repository.observeRecords().first().single()
        val gateway = FakePayoutGateway(checkFailure = IllegalStateException("offline"))
        val controller = WithdrawRecordsController(repository, gateway)
        controller.refreshRecord(original)
        assertEquals(original, repository.observeRecords().first().single())
        controller.refreshRecord(original.copy(serverRecordNo = null))
        assertEquals(listOf("1"), gateway.checkedRecords)
    }

    private suspend fun addPending(repository: WithdrawalRepository, index: Int) {
        repository.record(
            amount = 0.5, method = "PIX", account = "account",
            serverRecordNo = index.toString(), nowMillis = index * 1_000L,
        )
    }

    private fun remoteRecords(count: Int, status: Int = 2) = (1..count).map {
        WithdrawPayoutRemoteRecord(recordNo = it.toString(), status = status)
    }
}
