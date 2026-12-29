package com.kineticafeel.shortdrama.data.economy

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [AdRevenueStore]：广告收益以美元入账、内部 micros 存储。
 * 重点验证逐曝光 sub-cent 累加无损（旧的分存储会把单笔 round 成 0）。
 */
class AdRevenueStoreTest {

    private val eps = 1e-9

    @Test
    fun startsAtZero() = runTest {
        val store = AdRevenueStore(FakeEconomyDao())
        assertEquals(0.0, store.currentAmount(), eps)
    }

    @Test
    fun addUsdConvertsToMicros() = runTest {
        val store = AdRevenueStore(FakeEconomyDao())
        store.add(1.5)
        assertEquals(1.5, store.currentAmount(), eps)
    }

    @Test
    fun subCentAccrualIsLossless() = runTest {
        val store = AdRevenueStore(FakeEconomyDao())
        // 单笔 $0.0003（= 300 micros），逐曝光累加 5 次 → $0.0015。分存储下每笔会被抹成 0。
        repeat(5) { store.add(0.0003) }
        assertEquals(0.0015, store.currentAmount(), eps)
    }

    @Test
    fun deductReducesAndClampsAtZero() = runTest {
        val store = AdRevenueStore(FakeEconomyDao())
        store.add(1.0)
        store.deduct(0.5)
        assertEquals(0.5, store.currentAmount(), eps)
        store.deduct(5.0)
        assertEquals(0.0, store.currentAmount(), eps)
    }

    @Test
    fun revenueFlowReflectsLatest() = runTest {
        val store = AdRevenueStore(FakeEconomyDao())
        store.add(2.25)
        assertEquals(2.25, store.revenue.first()!!, eps)
    }
}
