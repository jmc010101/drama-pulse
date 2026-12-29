package com.kineticafeel.shortdrama.pushintegration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResidentFailureHandlingTest {
    @Test fun failedDatabaseObserverCanRecoverOnNextRefresh() = runTest {
        val refreshes = MutableStateFlow(0)
        val errors = mutableListOf<Throwable>()
        val shown = mutableListOf<Int>()
        val observer = backgroundScope.launch {
            refreshes.collectResidentUpdates(errors::add) { revision ->
                coroutineScope {
                    launch {
                        if (revision == 0) error("database read failed")
                        shown += revision
                        awaitCancellation()
                    }
                }
            }
        }
        runCurrent()
        assertEquals(1, errors.size)
        assertTrue(observer.isActive)
        refreshes.value = 1
        runCurrent()
        assertEquals(listOf(1), shown)
        assertEquals(1, errors.size)
    }

    @Test fun modeChangeAndShutdownCancelChildrenWithoutFailureFallback() = runTest {
        val refreshes = MutableStateFlow(0)
        val started = mutableListOf<Int>()
        val stopped = mutableListOf<Int>()
        val errors = mutableListOf<Throwable>()
        val observer = backgroundScope.launch {
            refreshes.collectResidentUpdates(errors::add) { revision ->
                coroutineScope {
                    launch {
                        started += revision
                        try { awaitCancellation() } finally { stopped += revision }
                    }
                }
            }
        }
        runCurrent()
        refreshes.value = 1
        runCurrent()
        assertEquals(listOf(0, 1), started)
        assertEquals(listOf(0), stopped)
        observer.cancelAndJoin()
        assertEquals(listOf(0, 1), stopped)
        assertTrue(errors.isEmpty())
    }

    @Test fun synchronousCancellationIsNotConvertedToFailure() {
        val cancellation = CancellationException("cancel")
        try {
            residentUpdateAttempt { throw cancellation }
            fail("Cancellation must escape")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
    }
}
