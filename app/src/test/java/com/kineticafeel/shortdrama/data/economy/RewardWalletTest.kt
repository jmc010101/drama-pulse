package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.config.AppMarket
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RewardWalletTest {
    private val dao = FakeEconomyDao()
    private val wallet = RewardWallet(dao, object : RewardTransaction {
        override suspend fun <T> run(block: suspend () -> T): T = block()
    })

    private fun dayStart(day: Long): Long =
        LocalDate.ofEpochDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private suspend fun exchange(
        id: String,
        terms: ExchangeTerms,
        day: Long,
        now: Long,
        spinEnabled: () -> Boolean = { true },
    ) = wallet.exchange(id, terms, { true }, spinEnabled, { true }) { dayStart(day) + now }

    @Test fun devCoinAdjustmentsUpdateTheObservedBalanceWithoutRecordingHistory() = runBlocking {
        wallet.devAdjustCoins(5_000)
        assertEquals(5_000L, wallet.coins.first())
        wallet.devAdjustCoins(5_000)
        assertEquals(10_000L, wallet.coins.first())
        wallet.devAdjustCoins(-5_000)
        assertEquals(5_000L, wallet.coins.first())
        assertEquals(emptyList<RewardEntryEntity>(), wallet.entries.first())
    }

    @Test fun devCoinDeductionStopsAtZeroAndPreservesExistingHistory() = runBlocking {
        val grant = RewardEntryEntity("grant", "COIN", 2_000, source = "daily_task", createdAtMillis = 1)
        wallet.credit(grant)

        wallet.devAdjustCoins(-5_000)
        assertEquals(0L, wallet.coins.first())
        wallet.devAdjustCoins(-5_000)
        assertEquals(0L, wallet.coins.first())
        assertEquals(listOf(grant), wallet.entries.first())
    }

    @Test fun watchAdsUsesInterstitialResultEvenWhenTrackingIsMissingOrStale() = runBlocking {
        val day = 21_000L
        val market = AppMarket.DEFAULT
        val now = dayStart(day)
        val claim = requireNotNull(wallet.prepareWatchAdsClaim(day, listOf(400L)))

        assertNull(wallet.grantWatchAdsCoins(claim, market, now, interstitialShown = false))
        assertNull(wallet.grantWatchAdsCoins(claim, market, now, interstitialShown = false, adSessionId = "stale"))
        assertEquals(0L, wallet.coins.first())
        assertEquals(0, dao.countGrants(WATCH_ADS_SOURCE, day))
        assertNull(dao.getTaskCounter(WATCH_ADS_WITHDRAW_EPISODES))

        val receipt = requireNotNull(wallet.grantWatchAdsCoins(claim, market, now, interstitialShown = true))
        assertEquals(400L, receipt.balanceAfter)
        assertNull(receipt.entry.adSessionId)
        assertNull(wallet.grantWatchAdsCoins(claim, market, now, interstitialShown = true, adSessionId = "late"))
        assertEquals(400L, wallet.coins.first())
        assertEquals(1, dao.countGrants(WATCH_ADS_SOURCE, day))
        assertEquals(1, dao.getTaskCounter(WATCH_ADS_WITHDRAW_EPISODES)?.count)
    }

    @Test fun watchAdsClaimsCommitOneSlotAndKeepTheOriginalDayAfterMidnight() = runBlocking {
        val day = 21_000L
        val market = AppMarket.DEFAULT
        val schedule = listOf(400L, 700L)
        assertNull(wallet.prepareWatchAdsClaim(day, schedule, requestedSlot = 2))
        val first = requireNotNull(wallet.prepareWatchAdsClaim(day, schedule))
        val entry = requireNotNull(wallet.grantWatchAdsCoins(
            first, market, dayStart(day + 1), interstitialShown = true, adSessionId = "base-ad",
        )).entry
        assertEquals("base-ad", entry.adSessionId)
        assertEquals(400L, entry.amount)
        assertEquals(day, entry.businessDay)
        assertNull(wallet.grantWatchAdsCoins(first, market, dayStart(day + 1), interstitialShown = true))
        assertEquals(0, dao.countGrants(WATCH_ADS_SOURCE, day + 1))
        assertEquals(700L, wallet.prepareWatchAdsClaim(day, schedule)?.amount)
        assertEquals(400L, wallet.prepareWatchAdsClaim(day + 1, schedule)?.amount)
        val bonus = requireNotNull(wallet.double(entry.id, dayStart(day + 1)))
        assertEquals(800L, bonus.balanceAfter)
        assertNull(bonus.entry.adSessionId)
        assertEquals(1, dao.getTaskCounter(WATCH_ADS_WITHDRAW_EPISODES)?.count)
        assertEquals(1, dao.countGrants(WATCH_ADS_SOURCE, day))
    }

    @Test fun watchAdsWithdrawalProgressCarriesAcrossDaysAndIsConsumedOnlyOnce() = runBlocking {
        val day = 21_000L
        val market = AppMarket.DEFAULT
        val schedule = listOf(400L)
        val playedEpisodes = TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5, claimedTier = 1)
        dao.upsertTaskCounter(playedEpisodes)
        dao.upsertWithdrawState(WithdrawStateEntity(watchBaselineCount = 4))
        wallet.credit(coinEntry("$WATCH_ADS_SOURCE:${day - 1}:1", 400, WATCH_ADS_SOURCE,
            dayStart(day - 1), market, day - 1))

        val first = requireNotNull(wallet.prepareWatchAdsClaim(day, schedule))
        assertNull(wallet.grantWatchAdsCoins(first, market, dayStart(day), interstitialShown = false))
        val receipt = requireNotNull(wallet.grantWatchAdsCoins(first, market, dayStart(day + 1) - 1, interstitialShown = true))
        assertNull(wallet.grantWatchAdsCoins(first, market, dayStart(day + 1), interstitialShown = true))
        val bonus = requireNotNull(wallet.double(receipt.entry.id, dayStart(day + 1), "double-ad"))
        assertEquals(400L, bonus.entry.amount)
        assertEquals("double-ad", bonus.entry.adSessionId)
        assertNull(wallet.prepareWatchAdsClaim(day, schedule))
        val second = requireNotNull(wallet.prepareWatchAdsClaim(day + 1, schedule))
        assertEquals(1, second.slot)
        requireNotNull(wallet.grantWatchAdsCoins(second, market, dayStart(day + 1), interstitialShown = true))

        val order = WithdrawalRecordEntity(
            amountCents = 1, method = "PIX", account = "test", status = WithdrawalStatus.PENDING.wire,
            createdAtMillis = dayStart(day + 1), settlementKey = "first-order",
        )
        assertEquals(playedEpisodes, dao.getTaskCounter(TaskProgressRepository.TASK_TOTAL_DRAMA))
        val noWatchId = dao.settleWithdrawal(order.copy(settlementKey = "no-watch"), 0, resetWatchProgress = false)
        assertEquals(0, dao.getWithdrawal(noWatchId)?.consumedWatchEpisodes)
        val id = dao.settleWithdrawal(order, requestedAdRevenueMicros = 0, resetWatchProgress = true)
        assertEquals(3, dao.getWithdrawal(id)?.consumedWatchEpisodes)

        val third = requireNotNull(wallet.prepareWatchAdsClaim(day + 2, schedule))
        requireNotNull(wallet.grantWatchAdsCoins(third, market, dayStart(day + 2), interstitialShown = true))
        assertEquals(id, dao.settleWithdrawal(order, requestedAdRevenueMicros = 0, resetWatchProgress = true))
        val nextId = dao.settleWithdrawal(order.copy(settlementKey = "next-order"), 0, resetWatchProgress = true)
        assertEquals(1, dao.getWithdrawal(nextId)?.consumedWatchEpisodes)
    }

    @Test fun watchAdsWithdrawalProgressResetsOnlyOnTheEligibleCheckIn() = runBlocking {
        val day = 21_000L
        val tier = "tier_04"
        val claim = requireNotNull(wallet.prepareWatchAdsClaim(day, listOf(400L)))
        requireNotNull(wallet.grantWatchAdsCoins(claim, AppMarket.DEFAULT, dayStart(day), interstitialShown = true))
        dao.upsertWithdrawWatchCycle(WithdrawWatchCycleEntity(tier, day, resetWatchProgressOnCheckIn = true))

        dao.upsertCheckInAndCompleteWithdrawWatchCycles(CheckInEntity(lastCheckInEpochDay = day))
        assertNull(dao.getWatchBaselineCount())
        dao.upsertCheckInAndCompleteWithdrawWatchCycles(CheckInEntity(lastCheckInEpochDay = day + 1))
        assertEquals(1, dao.getWatchBaselineCount())
        assertNull(dao.getWithdrawWatchCycle(tier))
    }

    @Test fun doubleUsesOriginalGrantAndIsIdempotent() = runBlocking {
        val first = RewardEntryEntity("grant", "COIN", 725, source = "daily_task", createdAtMillis = 1, doubleEligible = true)
        assertEquals(725L, wallet.credit(first)?.balanceAfter)
        assertNull(wallet.credit(first.copy(amount = 1200)))
        assertEquals(725L, wallet.double("grant", 2)?.entry?.amount)
        assertNull(wallet.double("grant", 3))
        assertEquals(1450L, dao.getCoins())
    }

    @Test fun exchangePreservesRemainderAndCreditsSubCentCash() = runBlocking {
        wallet.credit(RewardEntryEntity("grant", "COIN", 21250, source = "daily_task", createdAtMillis = 1))
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 20000, 100, BigDecimal("45.453"), BigDecimal.ONE, 3)
        assertEquals(963603L, (exchange("exchange", terms, 12, 4) as WalletExchangeResult.Success).cash.amount)
        assertEquals(50L, dao.getCoins())
        assertEquals(963603L, dao.getBalanceMicros())
        assertEquals(-21200L, dao.entry("exchange:coins")?.amount)
        assertEquals(1, dao.countSpinOpportunities(12))
        assertEquals(963603L, (exchange("exchange", terms, 12, 4) as WalletExchangeResult.Success).cash.amount)
        assertEquals(963603L, dao.getBalanceMicros())
    }

    @Test fun exchangeRoundsMinimumToUsableStepAndChecksSpinDayAndMarket() = runBlocking {
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 601, 200, BigDecimal("3.25"), BigDecimal("0.4"), 1)
        wallet.credit(RewardEntryEntity("grant", "COIN", 799, source = "daily_task", createdAtMillis = 1))
        assertEquals(WalletExchangeResult.Blocked(799, 800), exchange("no", terms, 12, 4))
        wallet.credit(RewardEntryEntity("new", "COIN", 1601, source = "daily_task", createdAtMillis = 1))
        exchange("yes", terms, 12, 4)
        assertNull(wallet.completeSpin("yes", "br", 12, 5, BigDecimal("0.01")))
        assertNull(wallet.completeSpin("yes", "us", 13, 5, BigDecimal("0.01")))
        val receipt = requireNotNull(wallet.completeSpin("yes", "us", 12, 5, BigDecimal("0.01")))
        assertEquals(10000L, receipt.entry.amount)
        assertNull(wallet.completeSpin("yes", "us", 12, 5, BigDecimal("10")))
    }

    @Test fun exchangeAndSpinRecheckTheCurrentActivityGateBeforeCommitting() = runBlocking {
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 10, 10, BigDecimal.ONE, BigDecimal.ONE, 1)
        wallet.credit(coinEntry("grant", 10, "daily_task", 1, AppMarket.DEFAULT))
        val withoutSpin = exchange("closed", terms, 12, 2) { false } as WalletExchangeResult.Success
        assertEquals(10L, withoutSpin.cashBalanceAfter)
        assertNull(withoutSpin.opportunity)
        wallet.credit(coinEntry("new_grant", 10, "daily_task", 3, AppMarket.DEFAULT))
        exchange("open", terms, 12, 4)
        assertNull(wallet.completeSpin("open", "us", 12, 5, BigDecimal("0.03")) { false })
        assertEquals(false, dao.spinOpportunity("open")?.used)
        assertEquals(30_020L, wallet.completeSpin("open", "us", 12, 6, BigDecimal("0.03"))?.balanceAfter)
    }

    @Test fun exchangeWithoutAnAvailableSpinSkipsRemoteTimeCheck() = runBlocking {
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 10, 10, BigDecimal.ONE, BigDecimal.ONE, 1)
        val checkSpinTime: suspend () -> Boolean = { error("Unexpected remote time check") }
        val now = { dayStart(12) }
        wallet.devAdjustCoins(9)
        val blocked = wallet.exchange("insufficient", terms, { true }, { true }, checkSpinTime, now)
        assertEquals(WalletExchangeResult.Blocked(9, 10), blocked)

        wallet.devAdjustCoins(1)
        val closed = wallet.exchange("closed", terms, { true }, { false }, checkSpinTime, now)
            as WalletExchangeResult.Success
        assertNull(closed.opportunity)

        wallet.devAdjustCoins(10)
        exchange("first", terms, 12, 4)
        wallet.devAdjustCoins(10)
        val atLimit = wallet.exchange("second", terms, { true }, { true }, checkSpinTime, now)
            as WalletExchangeResult.Success
        assertNull(atLimit.opportunity)
        assertEquals(30L, atLimit.cashBalanceAfter)
    }

    @Test fun failedSpinTimeCheckStillExchangesCashAndReplayDoesNotCheckAgain() = runBlocking {
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 10, 10, BigDecimal.ONE, BigDecimal.ONE, 1)
        wallet.devAdjustCoins(10)
        var checks = 0
        val exchanged = wallet.exchange("exchange", terms, { true }, { true }, {
            checks++
            false
        }) { dayStart(12) } as WalletExchangeResult.Success
        assertEquals(1, checks)
        assertEquals(10L, exchanged.cashBalanceAfter)
        assertNull(exchanged.opportunity)
        assertEquals(0L, dao.getCoins())

        val replay = wallet.exchange("exchange", terms, { true }, { true }, { error("Replayed time check") }) {
            dayStart(12)
        } as WalletExchangeResult.Success
        assertEquals(exchanged.cash, replay.cash)
        assertEquals(10L, dao.getBalanceMicros())
        assertEquals(false, replay.newlyCommitted)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun exchangeUsesSuccessfulTimeCheckEvenWhenItTakesMoreThanTwoSeconds() = runTest {
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 10, 10, BigDecimal.ONE, BigDecimal.ONE, 1)
        wallet.devAdjustCoins(10)
        val result = wallet.exchange("slow_check", terms, { true }, { true }, {
            delay(2_500)
            true
        }) { dayStart(12) } as WalletExchangeResult.Success

        assertEquals(2_500L, testScheduler.currentTime)
        assertEquals("slow_check", result.opportunity?.exchangeId)
        assertEquals(10L, result.cashBalanceAfter)
    }

    @Test fun exchangeUsesTheBusinessDayAndBalanceFromAfterTheTimeCheck() = runBlocking {
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 10, 10, BigDecimal.ONE, BigDecimal.ONE, 1)
        wallet.devAdjustCoins(10)
        var now = dayStart(13) - 1
        val result = wallet.exchange("midnight", terms, { true }, { true }, {
            now = dayStart(13)
            wallet.devAdjustCoins(10)
            true
        }) { now } as WalletExchangeResult.Success
        assertEquals(20L, result.coinsUsed)
        assertEquals(13L, result.opportunity?.businessDay)
        assertEquals(13L, result.cash.businessDay)
        assertEquals(0, dao.countSpinOpportunities(12))
    }

    @Test fun exchangeRechecksTheDailyLimitWhenAnotherExchangeCommitsDuringTheTimeCheck() = runBlocking {
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 10, 10, BigDecimal.ONE, BigDecimal.ONE, 1)
        wallet.devAdjustCoins(10)
        val checking = CompletableDeferred<Unit>()
        val resumeCheck = CompletableDeferred<Boolean>()
        val pending = async {
            wallet.exchange("pending", terms, { true }, { true }, {
                checking.complete(Unit)
                resumeCheck.await()
            }) { dayStart(12) }
        }
        checking.await()
        val other = exchange("other", terms, 12, 4) as WalletExchangeResult.Success
        assertEquals("other", other.opportunity?.exchangeId)
        wallet.devAdjustCoins(10)
        resumeCheck.complete(true)

        val result = pending.await() as WalletExchangeResult.Success
        assertNull(result.opportunity)
        assertEquals(1, dao.countSpinOpportunities(12))
        assertEquals(20L, dao.getBalanceMicros())
    }

    @Test fun exchangeAbortsIfTheMarketChangesDuringTheTimeCheck() = runBlocking {
        val terms = ExchangeTerms("us", "USD", BigDecimal.ONE, 10, 10, BigDecimal.ONE, BigDecimal.ONE, 1)
        wallet.devAdjustCoins(10)
        var marketCurrent = true
        val result = wallet.exchange("market", terms, { marketCurrent }, { true }, {
            marketCurrent = false
            true
        }) { dayStart(12) }
        assertEquals(WalletExchangeResult.MarketChanged, result)
        assertEquals(10L, dao.getCoins())
        assertNull(dao.getBalanceMicros())
    }

    @Test fun privilegeGrantRoundsOnceAgainstTheLatestCashBalance() = runBlocking {
        dao.upsertBalance(BalanceEntity(amountMicros = 1_456_789))
        val target = BigDecimal("10.60")
        val grant = wallet.grantPrivilegeShortfall("privilege", target, 1, AppMarket.DEFAULT)
        assertEquals(10_000_000L, grant?.entry?.amount)
        assertEquals(11_456_789L, grant?.balanceAfter)
        assertNull(wallet.grantPrivilegeShortfall("privilege", BigDecimal("11.90"), 2, AppMarket.DEFAULT))
        assertNull(wallet.grantPrivilegeShortfall("next_session", target, 3, AppMarket.DEFAULT))
        assertEquals(11_456_789L, dao.getBalanceMicros())
    }
}
