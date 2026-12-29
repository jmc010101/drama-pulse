package com.kineticafeel.push

import android.app.Notification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PushFailureHandlingTest {
    @Test fun failedDispatchReleasesLockAndNextTriggerStillWorks() = runTest {
        val coordinator = PushDispatchCoordinator { 0L }
        val errors = mutableListOf<Throwable>()
        val failure = dispatchPushSafely(errors::add) {
            coordinator.withLock { throw IllegalStateException("ledger unavailable") }
        }
        assertEquals("dispatch_error", failure.skippedReason)
        assertTrue(failure.displayedTypes.isEmpty())
        val success = dispatchPushSafely(errors::add) {
            coordinator.withLock { PushDispatchResult(displayedTypes = listOf("check_in")) }
        }
        assertEquals(listOf("check_in"), success.displayedTypes)
        assertEquals(1, errors.size)
    }

    @Test fun dispatchCancellationEscapesAndDoesNotReportFailure() = runTest {
        val entered = CompletableDeferred<Unit>()
        val errors = mutableListOf<Throwable>()
        var completedNormally = false
        val job = launch {
            dispatchPushSafely(errors::add) {
                entered.complete(Unit)
                awaitCancellation()
            }
            completedNormally = true
        }
        entered.await()
        job.cancelAndJoin()
        assertFalse(completedNormally)
        assertTrue(errors.isEmpty())
    }

    @Test fun cleanupContinuesAfterCallbackAndForegroundStopFailures() {
        val calls = mutableListOf<String>()
        runResidentCleanup(
            "callback" to { calls += "callback"; error("player unavailable") },
            "timer" to { calls += "timer" },
            "foreground" to { calls += "foreground"; throw SecurityException("system rejected") },
            "service" to { calls += "service" },
        )
        assertEquals(listOf("callback", "timer", "foreground", "service"), calls)
    }

    @Test fun cancellationIsRethrownOnlyAfterCleanupFinishes() {
        val cancellation = CancellationException("cancel")
        var finished = false
        try {
            runResidentCleanup(
                "callback" to { throw cancellation },
                "finish" to { finished = true },
            )
            fail("Cancellation must escape")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
        assertTrue(finished)
    }

    @Test fun throwingPlaybackCallbackCannotRetainSessionOrRunTwice() {
        var callbacks = 0
        ResidentNotifications.state.set(ResidentServiceMode.PLAYBACK, Notification())
        ResidentNotifications.playing = true
        ResidentNotifications.togglePlayback = {}
        ResidentNotifications.onServiceStopped = { callbacks++; error("player released") }
        try {
            ResidentNotifications.clearSession()
            assertNull(ResidentNotifications.state.content)
            assertNull(ResidentNotifications.togglePlayback)
            assertNull(ResidentNotifications.onServiceStopped)
            assertFalse(ResidentNotifications.playing)
            ResidentNotifications.clearSession()
            assertEquals(1, callbacks)
        } finally {
            ResidentNotifications.clearPlayback()
        }
    }
}
