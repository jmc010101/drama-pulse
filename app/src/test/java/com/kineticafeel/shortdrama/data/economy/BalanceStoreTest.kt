package com.kineticafeel.shortdrama.data.economy

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [BalanceStore]：现金余额累加 / 扣减（微单位精度，clamp ≥0，从 0 播种）。 */
class BalanceStoreTest {

    private val eps = 1e-9

    @Test
    fun firstHomeSubscriptionInitializesAnEmptyDatabaseAtZero() = runTest {
        val dao = FakeEconomyDao()
        assertNull(dao.getBalanceCents())
        val store = BalanceStore(dao)
        // Home / B subscribe directly without visiting a page that calls ensureSeeded().
        assertEquals(0.0, store.balance.first())
        assertEquals(0L, dao.getBalanceCents())
    }

    @Test
    fun repeatedSubscriptionsPreserveExistingBalanceAndLaterChanges() = runTest {
        val store = BalanceStore(FakeEconomyDao())
        store.add(12.34)
        assertEquals(12.34, store.balance.first())
        assertEquals(12.34, store.balance.first())
        store.deduct(2.0)
        assertEquals(10.34, store.balance.first())
    }

    @Test
    fun seedsAtZero() = runTest {
        val store = BalanceStore(FakeEconomyDao())
        assertEquals(0.0, store.currentAmount(), eps)
    }

    @Test
    fun addAccumulates() = runTest {
        val store = BalanceStore(FakeEconomyDao())
        store.add(8.0)
        store.add(0.30)
        assertEquals(8.30, store.currentAmount(), eps)
    }

    @Test
    fun deductReducesBalance() = runTest {
        val store = BalanceStore(FakeEconomyDao())
        store.add(100.0)
        store.deduct(30.0)
        assertEquals(70.0, store.currentAmount(), eps)
    }

    @Test
    fun deductClampsAtZero() = runTest {
        val store = BalanceStore(FakeEconomyDao())
        store.add(0.30)
        store.deduct(1.0)
        assertEquals(0.0, store.currentAmount(), eps)
    }

    @Test
    fun preservesSubCentRemainders() = runTest {
        val store = BalanceStore(FakeEconomyDao())
        store.add(0.005)
        store.add(0.004)
        assertEquals(0.009, store.currentAmount(), eps)
    }
}
