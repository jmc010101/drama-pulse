package com.kineticafeel.push

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResidentPushTimerTest {
    private val defaultPolicy = PushTimerPolicy(enabled = true, serviceTimerIntervalMinutes = 15)
    private val interval = 15 * 60_000L

    @Test fun firstTickIsDelayedAndRepeatedStartsDoNotDuplicateOrResetIt() = runTest {
        val policies = MutableStateFlow<PushTimerPolicy?>(defaultPolicy)
        val ticks = mutableListOf<Long>()
        val timer = ResidentPushTimer(backgroundScope, policies, { ticks += testScheduler.currentTime })
        timer.start()
        runCurrent()
        advanceTimeBy(interval / 2)
        timer.start() // Notification refresh or A/B mode change.
        policies.value = defaultPolicy.copy()
        runCurrent()
        advanceTimeBy(interval / 2)
        assertTrue(ticks.isEmpty())
        runCurrent()
        assertEquals(listOf(interval), ticks)
        advanceTimeBy(interval)
        runCurrent()
        assertEquals(listOf(interval, interval * 2), ticks)
        timer.stop()
        advanceTimeBy(interval * 3)
        runCurrent()
        assertEquals(2, ticks.size)
        timer.start()
        runCurrent()
        advanceTimeBy(interval)
        runCurrent()
        assertEquals(3, ticks.size)
        timer.stop()
    }

    @Test fun configChangesReplaceOneLoopAndDisableStopsTicks() = runTest {
        val policies = MutableStateFlow<PushTimerPolicy?>(null)
        var ticks = 0
        val timer = ResidentPushTimer(backgroundScope, policies, { ticks++ })
        timer.start()
        runCurrent()
        advanceTimeBy(interval * 2)
        assertEquals(0, ticks)
        policies.value = defaultPolicy
        runCurrent()
        advanceTimeBy(interval / 2)
        policies.value = defaultPolicy.copy(serviceTimerIntervalMinutes = 30)
        runCurrent()
        advanceTimeBy(interval)
        runCurrent()
        assertEquals(0, ticks)
        advanceTimeBy(interval)
        runCurrent()
        assertEquals(1, ticks)
        policies.value = defaultPolicy.copy(enabled = false)
        runCurrent()
        advanceTimeBy(interval * 4)
        runCurrent()
        assertEquals(1, ticks)
        policies.value = defaultPolicy
        runCurrent()
        advanceTimeBy(interval)
        runCurrent()
        assertEquals(2, ticks)
        timer.stop()
    }

    @Test fun shutdownCancelsInFlightTickAndErrorsDoNotKillFutureTicks() = runTest {
        val policies = MutableStateFlow<PushTimerPolicy?>(defaultPolicy)
        var calls = 0
        val cancelled = CompletableDeferred<Unit>()
        val errors = mutableListOf<String>()
        val timer = ResidentPushTimer(backgroundScope, policies, {
            calls++
            if (calls == 1) error("evaluation failed")
            try { awaitCancellation() } finally { cancelled.complete(Unit) }
        }, { event, _, _ -> errors += event })
        timer.start()
        runCurrent()
        advanceTimeBy(interval)
        runCurrent()
        assertTrue("timer_tick_error" in errors)
        advanceTimeBy(interval)
        runCurrent()
        assertEquals(2, calls)
        // A slow tick is awaited; it must not overlap itself.
        advanceTimeBy(interval * 3)
        runCurrent()
        assertEquals(2, calls)
        timer.stop()
        runCurrent()
        assertTrue(cancelled.isCompleted)
        advanceTimeBy(interval * 2)
        runCurrent()
        assertEquals(2, calls)
    }
}
