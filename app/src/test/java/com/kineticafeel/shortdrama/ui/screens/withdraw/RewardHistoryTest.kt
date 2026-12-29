package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.data.economy.RewardEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class RewardHistoryTest {
    @Test
    fun doubleAppearsInTheOriginalRewardRowAndLeavesLaterRewardsAboveIt() {
        val base = coin("original", amount = 400, time = 100)
        val later = coin("later", amount = 50, time = 150)
        val double = coin("double", amount = 400, time = 200, baseId = base.id)

        val rows = rewardHistoryRows(listOf(base, later, double))

        assertEquals(listOf(later.id, base.id), rows.map { it.entry.id })
        assertEquals(listOf(50L, 800L), rows.map { it.totalAmount })
        assertEquals(listOf(false, true), rows.map { it.doubled })
    }

    @Test
    fun negativeExchangeAndWithdrawalRowsStayVisibleAsTheirOwnEntries() {
        val spend = coin("exchange-coins", amount = -2_500, time = 300).copy(exchangeId = "exchange")
        val withdrawal = RewardEntryEntity(
            id = "withdrawal:17",
            asset = "CASH",
            amount = -40_000,
            localAmount = "-0.20",
            currency = "BRL",
            source = "withdrawal",
            createdAtMillis = 200,
            market = "br",
        )
        val rows = rewardHistoryRows(listOf(withdrawal, spend))

        assertEquals(listOf(-2_500L, -40_000L), rows.map { it.totalAmount })
        assertEquals("exchange", rows.first().entry.exchangeId)
        assertEquals("BRL", rows.last().entry.currency)
        assertEquals("-0.20", rows.last().entry.localAmount)
    }

    private fun coin(id: String, amount: Long, time: Long, baseId: String? = null) = RewardEntryEntity(
        id = id,
        asset = "COIN",
        amount = amount,
        currency = "COIN",
        source = "daily_task",
        createdAtMillis = time,
        baseGrantId = baseId,
    )
}
