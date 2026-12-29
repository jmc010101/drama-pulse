package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LotteryStoreTest {

    @Test
    fun `losing draw activates lottery tier without a next watch benefit`() {
        val store = LotteryStore(FakeSharedPreferences())

        store.markDrawn(grantedWatchThreshold = null)

        assertTrue(store.current().drawn)
        assertNull(store.current().pendingWatchThreshold)
    }

    @Test
    fun `winning draw persists zero waiver or positive override`() {
        val waived = LotteryStore(FakeSharedPreferences())
        val overridden = LotteryStore(FakeSharedPreferences())

        waived.markDrawn(grantedWatchThreshold = 0)
        overridden.markDrawn(grantedWatchThreshold = 5)

        assertEquals(0, waived.current().pendingWatchThreshold)
        assertEquals(5, overridden.current().pendingWatchThreshold)
    }

    @Test
    fun `unused benefit survives later draws until explicitly consumed`() {
        val prefs = FakeSharedPreferences()
        val store = LotteryStore(prefs)
        store.markDrawn(grantedWatchThreshold = 5)

        val restored = LotteryStore(prefs)
        restored.markDrawn(grantedWatchThreshold = 0)
        assertEquals(5, restored.current().pendingWatchThreshold)

        restored.consumeNextWatchBenefit()
        assertNull(restored.current().pendingWatchThreshold)
    }
}
