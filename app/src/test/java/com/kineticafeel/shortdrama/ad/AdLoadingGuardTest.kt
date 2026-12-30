package com.kineticafeel.shortdrama.ad

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AdLoadingGuardTest {
    @Test fun cancellationOnlyClosesTheRequestsOwnWindowAndStopsNavigation() = runTest {
        val dismissed = mutableListOf<String>()
        var advanced = false
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            withAdLoading<Unit>({ dismissed.add("first") }) { awaitCancellation() }
            advanced = true
        }
        val result = withAdLoading({ dismissed.add("second") }) {
            first.cancelAndJoin()
            assertEquals(listOf("first"), dismissed)
            "ready"
        }
        assertEquals("ready", result)
        assertEquals(listOf("first", "second"), dismissed)
        assertFalse(advanced)
    }

    @Test fun loadExceptionAlsoDismissesOnce() = runTest {
        var dismissals = 0
        val failure = runCatching {
            withAdLoading<Unit>({ dismissals++ }) { error("load failed") }
        }.exceptionOrNull()
        assertEquals("load failed", failure?.message)
        assertEquals(1, dismissals)
    }
}
