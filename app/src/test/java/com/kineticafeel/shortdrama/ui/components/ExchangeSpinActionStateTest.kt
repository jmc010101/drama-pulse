package com.kineticafeel.shortdrama.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ExchangeSpinActionStateTest {
    @Test
    fun adRequestLoadsThenFailureRestoresTheAvailableAction() {
        assertEquals(SpinActionState.LOADING, spinActionState(busy = true, winningIndex = null, remainingToday = 1))
        assertEquals(SpinActionState.AVAILABLE, spinActionState(busy = false, winningIndex = null, remainingToday = 1))
    }

    @Test
    fun wheelAnimationDisablesTheActionWithoutShowingAdLoading() {
        assertEquals(SpinActionState.DISABLED, spinActionState(busy = true, winningIndex = 0, remainingToday = 1))
        assertEquals(SpinActionState.DISABLED, spinActionState(busy = false, winningIndex = 0, remainingToday = 0))
    }
}
