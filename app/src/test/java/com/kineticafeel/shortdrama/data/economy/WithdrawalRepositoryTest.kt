package com.kineticafeel.shortdrama.data.economy

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [WithdrawalRepository]：提现记录落库 / 读取（分精度、按时间倒序、默认待审核）。 */
class WithdrawalRepositoryTest {

    private val eps = 1e-9

    @Test
    fun startsEmpty() = runTest {
        val repo = WithdrawalRepository(FakeEconomyDao())
        assertEquals(0, repo.observeRecords().first().size)
    }

    @Test
    fun recordPersistsFieldsAndCents() = runTest {
        val repo = WithdrawalRepository(FakeEconomyDao())
        repo.record(
            amount = 0.30,
            tierId = "tier_02",
            method = "PIX",
            account = "maria@email.com",
            nowMillis = 1_000L,
            originalCurrencyCode = "IDR",
            originalAmount = 1500.0,
        )

        val record = repo.observeRecords().first().single()
        assertEquals(0.30, record.amount, eps)
        assertEquals("IDR", record.originalCurrencyCode)
        assertEquals(1500.0, record.originalAmount!!, eps)
        assertEquals("tier_02", record.tierId)
        assertEquals("PIX", record.method)
        assertEquals("maria@email.com", record.account)
        assertNull(record.serverRecordNo)
        assertEquals(WithdrawalStatus.PENDING, record.status)
        assertEquals(1_000L, record.createdAtMillis)
    }

    @Test
    fun recordsOrderedByTimeDescending() = runTest {
        val repo = WithdrawalRepository(FakeEconomyDao())
        repo.record(amount = 0.30, method = "PIX", account = "a", nowMillis = 1_000L)
        repo.record(amount = 100.0, method = "PIX", account = "a", nowMillis = 2_000L)

        val records = repo.observeRecords().first()
        assertEquals(2, records.size)
        assertEquals(100.0, records[0].amount, eps) // 最新在前
        assertEquals(0.30, records[1].amount, eps)
    }

    @Test
    fun recordStoresServerRecordNoAndPendingServerRecordsOnlyReturnsPendingRemoteRecords() = runTest {
        val repo = WithdrawalRepository(FakeEconomyDao())
        repo.record(amount = 0.30, method = "PIX", account = "local", nowMillis = 1_000L)
        val remoteId = repo.record(
            amount = 0.50,
            method = "PIX",
            account = "remote",
            serverRecordNo = "record_001",
            nowMillis = 2_000L,
        )
        repo.record(
            amount = 1.00,
            method = "PIX",
            account = "credited",
            serverRecordNo = "record_002",
            status = WithdrawalStatus.CREDITED,
            nowMillis = 3_000L,
        )

        val pendingRemote = repo.pendingServerRecords()
        assertEquals(1, pendingRemote.size)
        assertEquals(remoteId, pendingRemote.single().id)
        assertEquals("record_001", pendingRemote.single().serverRecordNo)
    }

    @Test
    fun updateStatusPersists() = runTest {
        val repo = WithdrawalRepository(FakeEconomyDao())
        val id = repo.record(
            amount = 0.50,
            method = "PIX",
            account = "remote",
            serverRecordNo = "record_001",
            nowMillis = 1_000L,
        )

        repo.updateStatus(id, WithdrawalStatus.FAILED)

        assertEquals(WithdrawalStatus.FAILED, repo.observeRecords().first().single().status)
    }
}
