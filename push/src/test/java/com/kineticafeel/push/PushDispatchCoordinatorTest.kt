package com.kineticafeel.push

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PushDispatchCoordinatorTest {
    @Test fun concurrentSourcesDeliverSameUnlimitedTypeOnlyOnceWithoutCooldown() = runTest {
        val coordinator = PushDispatchCoordinator { testScheduler.currentTime }
        var sends = 0
        for (source in PushTriggerSource.entries) {
            val receivedAt = coordinator.receivedAt()
            launch {
                coordinator.withLock {
                    if (!coordinator.isDuplicate("cash_out_marketing", receivedAt)) {
                        delay(10_000) // Another trigger can arrive during slow business evaluation.
                        sends++
                        coordinator.recordShown("cash_out_marketing")
                    }
                }
            }
        }
        advanceUntilIdle()
        assertEquals(1, sends)
    }

    @Test fun shortWindowIsPerTypeAndOnlySuccessfulSendsAreRecorded() = runTest {
        var now = 0L
        val coordinator = PushDispatchCoordinator { now }
        coordinator.withLock {
            assertFalse(coordinator.isDuplicate("check_in", 0))
            // Failed display has no record and remains retryable.
            assertFalse(coordinator.isDuplicate("check_in", 0))
            coordinator.recordShown("check_in")
            now = 4_999
            assertTrue(coordinator.isDuplicate("check_in", coordinator.receivedAt()))
            assertFalse(coordinator.isDuplicate("cash_out_marketing", coordinator.receivedAt()))
            now = 5_000
            assertFalse(coordinator.isDuplicate("check_in", coordinator.receivedAt()))
            coordinator.clear()
            assertFalse(coordinator.isDuplicate("check_in", 0))
        }
    }

    @Test fun cancellingServiceTickWaitingForLockDoesNotSendOrBlockOtherSources() = runTest {
        val coordinator = PushDispatchCoordinator { testScheduler.currentTime }
        val first = launch { coordinator.withLock { delay(10_000) } }
        runCurrent()
        var cancelledTickSent = false
        val timer = launch { coordinator.withLock { cancelledTickSent = true } }
        runCurrent()
        timer.cancel()
        var nextSent = false
        launch { coordinator.withLock { nextSent = true } }
        advanceUntilIdle()
        assertTrue(first.isCompleted)
        assertFalse(cancelledTickSent)
        assertTrue(nextSent)
    }
}
