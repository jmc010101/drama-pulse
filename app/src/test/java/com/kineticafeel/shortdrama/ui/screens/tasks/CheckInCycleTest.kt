package com.kineticafeel.shortdrama.ui.screens.tasks

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.economy.CheckInEntity
import com.kineticafeel.shortdrama.data.economy.FakeEconomyDao
import com.kineticafeel.shortdrama.data.economy.RewardTransaction
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.economy.WithdrawWatchCycleEntity
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckInCycleTest {
    private val dao = FakeEconomyDao()
    private val amounts = listOf(310L, 420L, 530L, 640L, 750L, 860L, 970L)
    private var date = LocalDate.of(2026, 12, 1)
    private val poolActions = mutableListOf<String>()
    private val wallet = RewardWallet(dao, object : RewardTransaction {
        override suspend fun <T> run(block: suspend () -> T): T = block()
    })

    private fun controller(market: AppMarket) = CheckInController(
        amounts = amounts,
        drawDays = if (market.supportsSpecialWithdraw) setOf(2, 7) else emptySet(),
        dao = dao,
        wallet = wallet,
        market = market,
        recordCashPoolCheckIn = { _, id -> poolActions.add(id) },
        nowMillis = { date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() },
    )

    @Test fun drawDaysGrantConfiguredCoinsAndOriginalWithdrawalProgressOnce() = runBlocking {
        val controller = controller(AppMarket.BRAZIL)
        val observation = launch { controller.observe() }
        try {
            for (day in 1..7) {
                controller.refreshToday()
                assertEquals(day in setOf(2, 7), controller.nextIsDrawDay)
                val outcome = requireNotNull(controller.autoCheckInToday(date.toEpochDay()))
                assertEquals(day, outcome.day)
                assertEquals(amounts[day - 1], outcome.receipt.entry.amount)
                assertEquals(day in setOf(2, 7), outcome.draw)
                assertNull(controller.autoCheckInToday(date.toEpochDay()))
                assertEquals(day, dao.getCheckIn()?.maxStreakCount)
                date = date.plusDays(1)
                yield()
            }
            assertEquals(amounts.sum(), dao.getCoins())
            val tier = "tier_04"
            dao.upsertWithdrawWatchCycle(WithdrawWatchCycleEntity(tier, date.minusDays(1).toEpochDay(), false))

            controller.refreshToday()
            assertEquals(0, controller.streak)
            assertEquals(1, controller.nextClaimableDay)
            assertTrue(controller.days.none { it.status == CheckInStatus.SIGNED })
            assertFalse(controller.nextIsDrawDay)
            val nextCycle = requireNotNull(controller.autoCheckInToday(date.toEpochDay()))
            assertEquals(1, nextCycle.day)
            assertEquals(amounts.first(), nextCycle.receipt.entry.amount)
            assertEquals(CheckInEntity(streakCount = 1, maxStreakCount = 7, lastCheckInEpochDay = date.toEpochDay()), dao.getCheckIn())
            assertEquals(amounts.sum() + amounts.first(), dao.getCoins())
            assertEquals("check_in:${date.toEpochDay()}", poolActions.last())
            assertEquals(8, poolActions.size)
            assertNull(controller.autoCheckInToday(date.toEpochDay()))
            assertNull(dao.getWithdrawWatchCycle(tier))

            date = date.plusDays(1)
            yield()
            controller.refreshToday()
            assertEquals(2, controller.nextClaimableDay)
            assertTrue(controller.nextIsDrawDay)
            val secondDay = requireNotNull(controller.autoCheckInToday(date.toEpochDay()))
            assertEquals(amounts[1], secondDay.receipt.entry.amount)
            assertTrue(secondDay.draw)
        } finally {
            observation.cancel()
        }
    }

    @Test fun missedSixthDayStartsAtDayOneAndCountsForCashPoolOnce() = runBlocking {
        dao.upsertCheckIn(CheckInEntity(streakCount = 5, lastCheckInEpochDay = date.minusDays(2).toEpochDay(),
            maxStreakCount = 7))
        val controller = controller(AppMarket.DEFAULT)
        val observation = launch { controller.observe() }
        try {
            yield()
            assertEquals(0, controller.streak)
            assertEquals(1, controller.nextClaimableDay)
            assertNull(controller.autoCheckInToday(date.minusDays(1).toEpochDay()))
            assertEquals(1, controller.autoCheckInToday(date.toEpochDay())?.day)
            assertEquals(amounts.first(), dao.getCoins())
            assertEquals(7, dao.getCheckIn()?.maxStreakCount)
            assertEquals(listOf("check_in:${date.toEpochDay()}"), poolActions)
            assertNull(controller.autoCheckInToday(date.toEpochDay()))
        } finally {
            observation.cancel()
        }
    }

    @Test fun standardMarketsKeepDayTwoAndSevenAsCoinOnlyDays() = runBlocking {
        val controller = controller(AppMarket.DEFAULT)
        for (day in listOf(2, 7)) {
            dao.upsertCheckIn(CheckInEntity(streakCount = day - 1, lastCheckInEpochDay = date.minusDays(1).toEpochDay()))
            val outcome = requireNotNull(controller.autoCheckInToday(date.toEpochDay()))
            assertFalse(outcome.draw)
            assertEquals(amounts[day - 1], outcome.receipt.entry.amount)
            date = date.plusDays(1)
        }
        assertTrue(dao.getCheckIn()!!.maxStreakCount == 7)
    }
}
