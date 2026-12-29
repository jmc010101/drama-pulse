package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.config.AppMarket
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OkSpinSettlementTest {
    private val at = 1_800_000_000_000L
    private val dao = FakeEconomyDao()
    private val payouts = mutableListOf<OkSpinPayoutEntity>()
    private val reports = mutableListOf<Double>()
    private var inTransaction = false
    private var commitFailure: Exception? = null
    private val wallet = RewardWallet(dao, object : RewardTransaction {
        override suspend fun <T> run(block: suspend () -> T): T {
            if (inTransaction) return block() // wallet.credit 复用外层结算事务。
            inTransaction = true
            try {
                val result = block()
                commitFailure?.let { throw it }
                return result
            } finally {
                inTransaction = false
            }
        }
    })
    private val payoutDao = object : OkSpinPayoutDao {
        override suspend fun insert(event: OkSpinPayoutEntity) {
            assertTrue(inTransaction)
            payouts += event
        }
        override suspend fun first() = payouts.firstOrNull()
        override suspend fun updateDelivery(id: String, retryCount: Int, nextAttemptAtMillis: Long, inFlight: Boolean): Unit =
            error("Unexpected delivery update")
        override suspend fun remove(id: String): Unit = error("Unexpected payout deletion")
    }

    private fun session(
        id: String,
        elapsed: Long = 30_000L,
        onRevenue: (Double) -> Unit = { reports += it },
    ): OkSpinSession {
        var now = 0L
        val timer = OkSpinTimer { now }
        timer.onListOpened()
        timer.setVisible(true)
        now = elapsed
        return OkSpinSession(id, "https://example.org", AppMarket.BRAZIL, 30_000L, 1, 1_000L,
            BigDecimal("7.2505"), "pt-BR", timer, onRevenue)
    }

    private suspend fun settle(session: OkSpinSession, active: () -> Boolean = { true }) =
        settleOkSpin(session, dao, payoutDao, wallet, { at }, active)

    @Test fun firstLoadReportsOncePerOpeningEvenWhenLeavingImmediatelyOrOutOfQuota() = runTest {
        val short = session("short", 0)
        assertTrue(reports.isEmpty())
        short.onListLoaded()
        short.onListLoaded()
        assertEquals(listOf(0.0072505), reports)
        assertEquals(OkSpinOutcome.INSUFFICIENT_PLAY_TIME, settle(short).outcome)
        assertTrue(payouts.isEmpty())
        assertNull(dao.getAdRevenueMicros())

        val qualified = session("qualified")
        qualified.onListLoaded()
        assertEquals(OkSpinOutcome.QUALIFIED, settle(qualified).outcome)
        val extra = session("extra")
        extra.onListLoaded()
        assertEquals(OkSpinOutcome.DAILY_LIMIT, settle(extra).outcome)
        assertEquals(List(3) { 0.0072505 }, reports)
        assertEquals(1, payouts.size)
    }

    @Test fun loadFinishingAfterReturnIsIgnored() = runTest {
        val closed = session("closed", 0)
        settle(closed)
        closed.onListLoaded()
        assertTrue(reports.isEmpty())
    }

    @Test fun qualifiedSettlementOnlyCreditsWalletAndQueuesPayout() = runTest {
        val first = session("round")
        val result = settle(first)
        assertEquals(OkSpinOutcome.QUALIFIED, result.outcome)
        assertEquals("interactive_ad:round", result.receipt?.entry?.id)
        assertTrue(reports.isEmpty())

        assertEquals(OkSpinOutcome.DUPLICATE, settle(first).outcome)
        assertEquals(OkSpinOutcome.DUPLICATE, settle(session("round")).outcome)
        assertEquals(OkSpinOutcome.DAILY_LIMIT, settle(session("next")).outcome)
        assertEquals(1_000L, dao.getCoins())
        assertEquals(7_251L, dao.getAdRevenueMicros())
        assertEquals(OkSpinPayoutEntity("interactive_ad:round", 0.0072505, "br", "pt-BR", at), payouts.single())
        assertTrue(reports.isEmpty())
    }

    @Test fun shortOrDisabledSessionsDoNotCreditOrQueuePayouts() = runTest {
        assertEquals(OkSpinOutcome.INSUFFICIENT_PLAY_TIME, settle(session("short", 29_999L)).outcome)
        assertEquals(OkSpinOutcome.UNAVAILABLE, settle(session("disabled")) { false }.outcome)
        var checks = 0
        assertEquals(OkSpinOutcome.UNAVAILABLE, settle(session("disabledAtCredit")) { ++checks == 1 }.outcome)
        assertNull(dao.getCoins())
        assertNull(dao.getAdRevenueMicros())
        assertTrue(payouts.isEmpty())
        assertTrue(reports.isEmpty())
    }

    @Test fun failedCommitDoesNotRepeatTheImpression() = runTest {
        val loaded = session("failed")
        loaded.onListLoaded()
        val failure = IllegalStateException("Commit failed")
        commitFailure = failure
        assertSame(failure, runCatching { settle(loaded) }.exceptionOrNull())
        assertEquals(listOf(0.0072505), reports)
    }

    @Test fun reportingFailurePreservesTheReceiptAndPendingPayout() = runTest {
        val loaded = session("round") {
            reports += it
            error("Dispatcher unavailable")
        }
        loaded.onListLoaded()
        loaded.onListLoaded()
        val result = settle(loaded)
        assertEquals(listOf(0.0072505), reports)
        assertEquals(OkSpinOutcome.QUALIFIED, result.outcome)
        assertEquals(payouts.single().id, result.receipt?.entry?.id)
        assertEquals(1_000L, dao.getCoins())
    }
}
