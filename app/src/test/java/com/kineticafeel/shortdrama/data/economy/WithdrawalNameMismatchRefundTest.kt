package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.config.WithdrawPayout
import com.kineticafeel.shortdrama.config.WithdrawThreshold
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.ui.screens.withdraw.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class WithdrawalNameMismatchRefundTest {
    private val mismatch = "provider: PAYEE_NAME_DOES_NOT_MATCH"
    private val tier = WithdrawTier(id = "tier_01", amount = 0.1,
        threshold = WithdrawThreshold(watch = 8), limit = 0, payout = WithdrawPayout(serviceTierIndex = 0))

    private class Fixture {
        val dao = FakeEconomyDao()
        val prefs = FakeSharedPreferences()
        val lottery = LotteryStore(prefs)
        val repo = WithdrawalRepository(dao, lottery, Dispatchers.Unconfined)

        suspend fun seed() {
            dao.upsertBalance(BalanceEntity(amountMicros = 100 * USD_MICROS_PER_CENT))
            dao.upsertAdRevenue(AdRevenueEntity(amountMicros = 1_000_000))
            dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 18))
            dao.upsertWithdrawState(WithdrawStateEntity(watchBaselineCount = 10))
        }

        suspend fun submit(
            namePresent: Boolean = true, currency: String = "BRL", method: String = "PIX",
            recordNo: String? = "1", resetWatch: Boolean = true, settlementKey: String? = null,
        ): Long = repo.record(
            amount = 0.1, tierId = "tier_01", method = method, account = "cpf", nowMillis = 1,
            originalCurrencyCode = currency, serverRecordNo = recordNo, settlementKey = settlementKey,
            settlement = WithdrawalSettlement(
                deductAdRevenue = recordNo != null, resetWatchProgress = resetWatch,
                namedApiPayout = namePresent,
                consumedLotteryWatchThreshold = lottery.current().pendingWatchThreshold,
            ),
        )
    }

    @Test fun duplicateSettlementDoesNotConsumeANewLotteryBenefit() = runTest {
        val f = Fixture()
        f.seed()
        val original = f.submit(settlementKey = "br:payout_1")
        f.lottery.markDrawn(8)
        assertEquals(original, f.submit(settlementKey = "br:payout_1"))
        assertEquals(8, f.lottery.current().pendingWatchThreshold)
        assertEquals(90L, f.dao.getBalanceCents())
        assertEquals(1, f.dao.observeRewardEntries().first().size)
    }

    private class Gateway(private val reason: String, private val status: Int = 3) : WithdrawPayoutGateway {
        override suspend fun submit(tierIndex: Int, account: PaymentAccount): WithdrawPayoutRecord? = error("Unexpected submit")
        override suspend fun check(recordNo: String) = WithdrawPayoutCheck(status, 0, reason)
        override suspend fun records(offset: Int) = listOf(WithdrawPayoutRemoteRecord("1", status, reason))
    }

    @Test fun devRefundRequiresANamedBrazilApiSnapshot() = runTest {
        val f = Fixture()
        f.seed()
        assertEquals(DevWithdrawalRefundResult.NO_SNAPSHOT, f.repo.devRefundLatestSnapshot())
        f.repo.record(amount = 0.1, method = "PIX", account = "legacy", serverRecordNo = "legacy",
            originalCurrencyCode = "BRL", nowMillis = 1)
        f.submit(namePresent = false)
        f.submit(recordNo = null)
        f.submit(currency = "IDR", method = "DANA")
        val balance = f.dao.getBalanceCents()
        val baseline = f.dao.getWatchBaselineCount()
        assertEquals(DevWithdrawalRefundResult.NO_SNAPSHOT, f.repo.devRefundLatestSnapshot())
        assertEquals(balance, f.dao.getBalanceCents())
        assertEquals(baseline, f.dao.getWatchBaselineCount())
    }

    @Test fun devRefundReturnsOnlyTheLastSnapshotAndNeverFallsBackToAnOlderOrder() = runTest {
        val f = Fixture()
        f.seed()
        val first = f.submit(recordNo = "1")
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 23))
        val second = f.submit(recordNo = "2")
        // Both API orders have the same timestamp; latest means most recently recorded snapshot.
        f.repo.record(amount = 0.1, method = "PIX", account = "local", nowMillis = 999)
        f.dao.addBalanceMicros(20 * USD_MICROS_PER_CENT, 0)
        assertEquals(DevWithdrawalRefundResult.REFUNDED, f.repo.devRefundLatestSnapshot())
        assertEquals(110L, f.dao.getBalanceCents())
        assertEquals(900_000L, f.dao.getAdRevenueMicros())
        assertEquals(18, f.dao.getWatchBaselineCount())
        assertFalse(f.dao.getWithdrawal(first)!!.nameMismatchRefunded)
        assertTrue(f.dao.getWithdrawal(second)!!.nameMismatchRefunded)
        assertEquals(DevWithdrawalRefundResult.ALREADY_REFUNDED, f.repo.devRefundLatestSnapshot())
        assertEquals(110L, f.dao.getBalanceCents())
        assertFalse(f.dao.getWithdrawal(first)!!.nameMismatchRefunded)
    }

    @Test fun devRefundPreservesCreditedOrdersAndDoesNotRefundAnOlderSnapshot() = runTest {
        val f = Fixture()
        f.seed()
        val first = f.submit(recordNo = "1")
        val second = f.submit(recordNo = "2")
        f.repo.updateStatus(second, WithdrawalStatus.CREDITED)
        assertEquals(DevWithdrawalRefundResult.ALREADY_CREDITED, f.repo.devRefundLatestSnapshot())
        assertEquals(80L, f.dao.getBalanceCents())
        assertEquals("credited", f.dao.getWithdrawal(second)!!.status)
        assertFalse(f.dao.getWithdrawal(first)!!.nameMismatchRefunded)
    }

    @Test fun devRefundAndSubsequentRealChecksSharePersistentReceiptsAndRestoreLotteryOnce() = runTest {
        val f = Fixture()
        f.seed()
        f.lottery.markDrawn(5)
        val id = f.submit()
        assertEquals(DevWithdrawalRefundResult.REFUNDED, f.repo.devRefundLatestSnapshot())
        assertEquals(5, f.lottery.current().pendingWatchThreshold)
        assertEquals("failed", f.dao.getWithdrawal(id)!!.status)
        assertEquals(emptyMap<String, Int>(), realPayoutCountsByTierId(listOf(tier), f.dao.observeWithdrawals().first()))
        val reloadedLottery = LotteryStore(f.prefs)
        val reloaded = WithdrawalRepository(f.dao, reloadedLottery, Dispatchers.Unconfined)
        assertEquals(DevWithdrawalRefundResult.ALREADY_REFUNDED, reloaded.devRefundLatestSnapshot())
        val record = reloaded.observeRecords().first().single()
        WithdrawRecordsController(reloaded, Gateway("invalid name"), allowNameMismatchRefund = true)
            .refreshRecord(record)
        assertEquals(100L, f.dao.getBalanceCents())
        reloadedLottery.consumeNextWatchBenefit()
        assertEquals(DevWithdrawalRefundResult.ALREADY_REFUNDED, reloaded.devRefundLatestSnapshot())
        assertNull(reloadedLottery.current().pendingWatchThreshold)
    }

    @Test fun concurrentDevRefundsOnlyReturnTheLatestSnapshotOnce() = runTest {
        val f = Fixture()
        f.seed()
        f.submit()
        val results = (1..8).map { async { f.repo.devRefundLatestSnapshot() } }.awaitAll()
        assertEquals(1, results.count { it == DevWithdrawalRefundResult.REFUNDED })
        assertEquals(7, results.count { it == DevWithdrawalRefundResult.ALREADY_REFUNDED })
        assertEquals(100L, f.dao.getBalanceCents())
        assertEquals(10, f.dao.getWatchBaselineCount())
    }

    @Test fun invalidNameUsesSameRecordsAndCheckRefundScope() = runTest {
        for ((currency, method) in listOf("BRL" to "PIX", "IDR" to "DANA", "IDR" to "OVO", "IDR" to "ShopeePay")) {
            for (reason in listOf("invalid name", "provider: Invalid Name; retry", "INVALID NAME")) {
                for (status in listOf(0, 1, 2, 3, 4, 5, 10)) {
                    for (allowRefund in listOf(false, true)) {
                        for (checkFirst in listOf(false, true)) {
                            val f = Fixture()
                            f.seed()
                            f.submit(currency = currency, method = method)
                            val record = f.repo.observeRecords().first().single()
                            val controller = WithdrawRecordsController(f.repo, Gateway(reason, status),
                                allowNameMismatchRefund = allowRefund)
                            if (checkFirst) controller.refreshRecord(record) else controller.refreshPendingRecords()
                            val refunded = allowRefund && status == 3
                            assertEquals(refunded, f.dao.getWithdrawal(record.id)!!.nameMismatchRefunded)
                            assertEquals(if (refunded) 100L else 90L, f.dao.getBalanceCents())
                            assertEquals(if (refunded) 10 else 18, f.dao.getWatchBaselineCount())
                            controller.refreshRecord(record)
                            controller.refreshPendingRecords()
                            assertEquals(if (refunded) 100L else 90L, f.dao.getBalanceCents())
                        }
                    }
                }
            }
        }
    }

    @Test fun recordsAndCheckRefundOnceInEitherOrderAcrossRestart() = runTest {
        for ((currency, method) in listOf("BRL" to "PIX", "IDR" to "DANA", "IDR" to "OVO", "IDR" to "ShopeePay")) {
            for (checkFirst in listOf(false, true)) {
                val f = Fixture()
                f.seed()
                f.lottery.markDrawn(5)
                val id = f.submit(currency = currency, method = method)
                assertNull(f.lottery.current().pendingWatchThreshold)
                assertEquals(90L, f.dao.getBalanceCents())
                assertEquals(18, f.dao.getWatchBaselineCount())
                val snapshot = f.dao.getWithdrawal(id)!!
                assertEquals(10 * 10_000L, snapshot.debitedBalanceMicros)
                assertEquals(100_000L, snapshot.debitedAdRevenueMicros)
                assertEquals(8, snapshot.consumedWatchEpisodes)

                // New earnings and viewing must be retained, not replaced by a pre-submit snapshot.
                f.dao.addBalanceMicros(20 * USD_MICROS_PER_CENT, 0)
                f.dao.addAdRevenueMicros(250_000)
                f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 21))
                val controller = WithdrawRecordsController(f.repo, Gateway(mismatch), allowNameMismatchRefund = true)
                val record = f.repo.observeRecords().first().single()
                if (checkFirst) controller.refreshRecord(record) else controller.refreshPendingRecords()
                controller.refreshRecord(record)
                controller.refreshPendingRecords()

                val reloadedLottery = LotteryStore(f.prefs)
                val reloaded = WithdrawalRepository(f.dao, reloadedLottery, Dispatchers.Unconfined)
                WithdrawRecordsController(reloaded, Gateway(mismatch), allowNameMismatchRefund = true).refreshRecord(record)
                reloaded.recoverConfirmedNameMismatchRefunds()
                assertEquals(120L, f.dao.getBalanceCents())
                assertEquals(1_250_000L, f.dao.getAdRevenueMicros())
                assertEquals(10, f.dao.getWatchBaselineCount()) // effective progress = 21 - 10 = 11
                assertEquals(21, f.dao.getTaskCounter(TaskProgressRepository.TASK_TOTAL_DRAMA)!!.count)
                assertEquals(5, reloadedLottery.current().pendingWatchThreshold)
                val failed = reloaded.observeRecords().first().single()
                assertEquals(WithdrawalStatus.FAILED, failed.status)
                assertTrue(failed.nameMismatchRefunded)
                assertEquals(mismatch, failed.failureReason)
                val rows = f.dao.observeWithdrawals().first()
                assertEquals(emptyMap<String, Int>(), realPayoutCountsByTierId(listOf(tier), rows))
                assertEquals(0, realPayoutCountForTierOnLocalDay(listOf(tier), rows, tier.id, 1))
                reloadedLottery.consumeNextWatchBenefit()
                reloaded.recoverConfirmedNameMismatchRefunds()
                assertNull(reloadedLottery.current().pendingWatchThreshold)
            }
        }
    }

    @Test fun differentControllersReceivingTheSameResultDoNotDoubleRefund() = runTest {
        for ((currency, method) in listOf("BRL" to "PIX", "IDR" to "DANA", "IDR" to "OVO", "IDR" to "ShopeePay")) {
            val f = Fixture()
            f.seed()
            f.submit(currency = currency, method = method)
            val record = f.repo.observeRecords().first().single()
            (1..8).map {
                async { WithdrawRecordsController(f.repo, Gateway(mismatch), allowNameMismatchRefund = true).refreshRecord(record) }
            }.awaitAll()
            assertEquals(100L, f.dao.getBalanceCents())
            assertEquals(10, f.dao.getWatchBaselineCount())
        }
    }

    @Test fun statusUpdatesWithoutBrazilRecordsOptInNeverRefundEvenWithMatchingReason() = runTest {
        val f = Fixture()
        f.seed()
        f.lottery.markDrawn(5)
        val id = f.submit()
        val record = f.repo.observeRecords().first().single()
        WithdrawRecordsController(f.repo, Gateway(mismatch)).refreshPendingRecords()
        WithdrawRecordsController(f.repo, Gateway(mismatch)).refreshRecord(record)
        f.repo.applyPayoutResult(id, 3, mismatch)
        assertEquals(90L, f.dao.getBalanceCents())
        assertEquals(18, f.dao.getWatchBaselineCount())
        assertFalse(f.dao.getWithdrawal(id)!!.nameMismatchRefunded)
        assertNull(f.lottery.current().pendingWatchThreshold)
        // A later explicit Brazil detail check may refund the same failed order.
        WithdrawRecordsController(f.repo, Gateway(mismatch), allowNameMismatchRefund = true).refreshRecord(record)
        assertEquals(100L, f.dao.getBalanceCents())
        assertEquals(5, f.lottery.current().pendingWatchThreshold)
    }

    @Test fun ordinaryStatusTransitionsRetainTheirExistingBehavior() = runTest {
        val f = Fixture()
        f.seed()
        val id = f.submit()
        for ((status, expected) in listOf(2 to "credited", 1 to "pending", 2 to "credited", 4 to "failed")) {
            f.repo.applyPayoutResult(id, status, null, allowNameMismatchRefund = true)
            assertEquals(expected, f.dao.getWithdrawal(id)!!.status)
            assertEquals(90L, f.dao.getBalanceCents())
            assertEquals(18, f.dao.getWatchBaselineCount())
        }
    }

    @Test fun ordinaryRecordWritesAndOtherMarketRecordsNeverReplayConfirmedLotteryRefunds() = runTest {
        val f = Fixture()
        f.seed()
        f.lottery.markDrawn(5)
        val id = f.submit()
        // Refund was confirmed on the Brazil records screen, but its preference write was interrupted.
        f.dao.applyPayoutResult(id, 3, mismatch, allowNameMismatchRefund = true)
        assertNull(f.lottery.current().pendingWatchThreshold)
        f.repo.record(amount = 0.1, method = "DANA", account = "wallet", nowMillis = 2)
        WithdrawRecordsController(f.repo, Gateway(mismatch)).refreshPendingRecords()
        assertNull(f.lottery.current().pendingWatchThreshold)
        WithdrawRecordsController(f.repo, Gateway(mismatch), allowNameMismatchRefund = true).refreshPendingRecords()
        assertEquals(5, f.lottery.current().pendingWatchThreshold)
    }

    @Test fun nonMatchingStatusOrReasonDoesNotRefundOrReleaseCounts() = runTest {
        for ((currency, method) in listOf("BRL" to "PIX", "IDR" to "DANA", "IDR" to "OVO", "IDR" to "ShopeePay")) {
            for ((status, reason) in listOf(0 to mismatch, 1 to mismatch, 2 to mismatch,
                4 to mismatch, 5 to mismatch, 10 to mismatch, 99 to mismatch, 3 to "OTHER_ERROR", 3 to null)) {
                val f = Fixture()
                f.seed()
                val id = f.submit(currency = currency, method = method)
                f.repo.applyPayoutResult(id, status, reason, allowNameMismatchRefund = true)
                assertEquals(90L, f.dao.getBalanceCents())
                assertEquals(900_000L, f.dao.getAdRevenueMicros())
                assertEquals(18, f.dao.getWatchBaselineCount())
                assertFalse(f.dao.getWithdrawal(id)!!.nameMismatchRefunded)
                assertEquals(mapOf(tier.id to 1), realPayoutCountsByTierId(listOf(tier), f.dao.observeWithdrawals().first()))
            }
        }
    }

    @Test fun nameMissingOtherMarketLocalAndLegacyOrdersAreIneligible() = runTest {
        for (kind in listOf("no-name", "united-states", "wrong-currency", "local", "legacy", "legacy-indonesia")) {
            val f = Fixture()
            f.seed()
            val id = when (kind) {
                "no-name" -> f.submit(namePresent = false)
                "united-states" -> f.submit(currency = "USD", method = "Email")
                "wrong-currency" -> f.submit(currency = "BRL", method = "DANA")
                "legacy-indonesia" -> f.repo.record(amount = 0.1, method = "DANA", account = "wallet",
                    originalCurrencyCode = "IDR", serverRecordNo = "1", nowMillis = 1)
                "local" -> f.submit(recordNo = null)
                else -> f.repo.record(amount = 0.1, method = "PIX", account = "cpf",
                    originalCurrencyCode = "BRL", serverRecordNo = "1", nowMillis = 1)
            }
            val balanceBefore = f.dao.getBalanceCents()
            val baselineBefore = f.dao.getWatchBaselineCount()
            f.repo.applyPayoutResult(id, 3, mismatch, allowNameMismatchRefund = true)
            assertEquals(balanceBefore, f.dao.getBalanceCents())
            assertEquals(baselineBefore, f.dao.getWatchBaselineCount())
            assertFalse(f.dao.getWithdrawal(id)!!.nameMismatchRefunded)
        }
    }

    @Test fun laterWithdrawalAndOutOfOrderRefundsPreserveActualConsumption() = runTest {
        val f = Fixture()
        f.seed()
        val first = f.submit()
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 23))
        val second = f.submit(recordNo = "2")
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 26))
        f.repo.applyPayoutResult(first, 3, mismatch, allowNameMismatchRefund = true)
        assertEquals(15, f.dao.getWatchBaselineCount()) // refund 8, preserve second debit of 5
        assertEquals(90L, f.dao.getBalanceCents())
        f.repo.applyPayoutResult(second, 3, mismatch, allowNameMismatchRefund = true)
        assertEquals(10, f.dao.getWatchBaselineCount())
        assertEquals(100L, f.dao.getBalanceCents())
    }

    @Test fun partialBalancesRefundOnlyWhatWasActuallyDebitedAndNoWatchGateDoesNotResetProgress() = runTest {
        val f = Fixture()
        f.seed()
        f.dao.upsertBalance(BalanceEntity(amountMicros = 3 * USD_MICROS_PER_CENT))
        f.dao.upsertAdRevenue(AdRevenueEntity(amountMicros = 7_000))
        val id = f.submit(resetWatch = false)
        assertEquals(0L, f.dao.getBalanceCents())
        f.repo.applyPayoutResult(id, 3, mismatch, allowNameMismatchRefund = true)
        assertEquals(3L, f.dao.getBalanceCents())
        assertEquals(7_000L, f.dao.getAdRevenueMicros())
        assertEquals(10, f.dao.getWatchBaselineCount())
    }

    @Test fun batchFailureWithoutReasonCanBeRefundedByLaterDetailCheck() = runTest {
        for ((currency, method) in listOf("BRL" to "PIX", "IDR" to "DANA", "IDR" to "OVO", "IDR" to "ShopeePay")) {
            val f = Fixture()
            f.seed()
            val id = f.submit(currency = currency, method = method)
            f.repo.applyPayoutResult(id, 3, null, allowNameMismatchRefund = true)
            assertEquals(90L, f.dao.getBalanceCents())
            WithdrawRecordsController(f.repo, Gateway(mismatch), allowNameMismatchRefund = true).refreshRecord(f.repo.observeRecords().first().single())
            assertEquals(100L, f.dao.getBalanceCents())
        }
    }

    @Test fun staleResultsCannotReactivateRefundedOrderAndCreditedOrderNeverRefunds() = runTest {
        for ((currency, method) in listOf("BRL" to "PIX", "IDR" to "DANA", "IDR" to "OVO", "IDR" to "ShopeePay")) {
            for (firstStatus in listOf(2, 3)) {
                val f = Fixture()
                f.seed()
                val id = f.submit(currency = currency, method = method)
                f.repo.applyPayoutResult(id, firstStatus, mismatch, allowNameMismatchRefund = true)
                for (status in if (firstStatus == 2) listOf(3, 3) else listOf(1, 2, 3, 3)) f.repo.applyPayoutResult(id, status, mismatch, allowNameMismatchRefund = true)
                assertEquals(if (firstStatus == 2) 90L else 100L, f.dao.getBalanceCents())
                assertEquals(if (firstStatus == 2) WithdrawalStatus.CREDITED else WithdrawalStatus.FAILED,
                    f.repo.observeRecords().first().single().status)
            }
        }
    }

    @Test fun recoveryCompletesLotteryRefundAfterRoomCommitAndPreservesAnotherWin() = runTest {
        for ((currency, method) in listOf("BRL" to "PIX", "IDR" to "DANA", "IDR" to "OVO", "IDR" to "ShopeePay")) {
            val f = Fixture()
            f.seed()
            f.lottery.markDrawn(5)
            val id = f.submit(currency = currency, method = method)
            f.lottery.markDrawn(2) // Won again while the submitted payout was pending.
            f.dao.applyPayoutResult(id, 3, mismatch, allowNameMismatchRefund = true) // Simulate process death before updating preferences.
            val store = LotteryStore(f.prefs)
            val repo = WithdrawalRepository(f.dao, store, Dispatchers.Unconfined)
            repo.recoverConfirmedNameMismatchRefunds()
            assertEquals(2, store.current().pendingWatchThreshold)
            store.consumeNextWatchBenefit()
            assertEquals(5, store.current().pendingWatchThreshold)
            store.consumeNextWatchBenefit()
            repo.recoverConfirmedNameMismatchRefunds()
            assertNull(store.current().pendingWatchThreshold)
            assertEquals(100L, f.dao.getBalanceCents())
        }
    }

    @Test fun recoveryNeverConsumesPendingOrdersOrDuplicatesAnUnconsumedBenefit() = runTest {
        val f = Fixture()
        f.seed()
        f.lottery.markDrawn(0)
        // Commit settlement without the follow-up preference write.
        val id = f.dao.settleWithdrawal(WithdrawalRecordEntity(
            amountCents = 10, method = "PIX", account = "cpf", serverRecordNo = "1",
            status = "pending", createdAtMillis = 1, originalCurrencyCode = "BRL",
            nameMismatchRefundEligible = true, consumedLotteryWatchThreshold = 0,
        ), requestedAdRevenueMicros = 100_000, resetWatchProgress = true)
        f.repo.recoverConfirmedNameMismatchRefunds()
        assertEquals(0, f.lottery.current().pendingWatchThreshold) // Pending orders cannot change benefits here.
        f.repo.applyPayoutResult(id, 3, mismatch, allowNameMismatchRefund = true)
        assertEquals(0, f.lottery.current().pendingWatchThreshold)
        f.repo.recoverConfirmedNameMismatchRefunds()
        f.lottery.consumeNextWatchBenefit()
        assertNull(f.lottery.current().pendingWatchThreshold)
    }

    @Test fun currentMarketFilterPreventsSameNumberedForeignOrderFromBeingUpdated() = runTest {
        for (wallet in IndonesiaTargetOrg.entries) {
            for (market in listOf(com.kineticafeel.shortdrama.config.AppMarket.BRAZIL,
                com.kineticafeel.shortdrama.config.AppMarket.INDONESIA)) {
                val f = Fixture()
                f.seed()
                f.submit()
                f.submit(currency = "IDR", method = wallet.displayName)
                val records = f.repo.observeRecords().first()
                val local = records.single { it.matchesNameCheckedMarket(market) }
                val foreign = records.single { !it.matchesNameCheckedMarket(market) }
                val controller = WithdrawRecordsController(f.repo, Gateway(mismatch), allowNameMismatchRefund = true) {
                    it.matchesNameCheckedMarket(market)
                }
                controller.refreshPendingRecords()
                controller.refreshRecord(foreign)
                controller.refreshRecord(local)
                assertEquals(90L, f.dao.getBalanceCents())
                assertEquals("pending", f.dao.getWithdrawal(foreign.id)!!.status)
                assertFalse(f.dao.getWithdrawal(foreign.id)!!.nameMismatchRefunded)
                assertTrue(f.dao.getWithdrawal(local.id)!!.nameMismatchRefunded)
            }
        }
    }
}
