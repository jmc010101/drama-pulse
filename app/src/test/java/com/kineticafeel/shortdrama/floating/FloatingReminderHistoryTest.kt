package com.kineticafeel.shortdrama.floating

import com.kineticafeel.shortdrama.data.db.DramaStateEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingReminderHistoryTest {
    @Test fun slowQueryTimesOutButRetryCanStillReadTheExistingHistory() = runTest {
        val drama = DramaStateEntity("watched-drama", title = "Story", watched = true)
        val result = loadFloatingReminderHistory { delay(6_000); drama }
        assertEquals(FloatingReminderHistoryResult.TimedOut, result)
        assertEquals(5_000L, testScheduler.currentTime)
        val retry = loadFloatingReminderHistory { drama }
        assertEquals(FloatingReminderHistoryResult.Loaded(drama), retry)
    }

    @Test fun successfulEmptyQueryIsDistinctFromTimeout() = runTest {
        val result = loadFloatingReminderHistory { null }
        assertEquals(FloatingReminderHistoryResult.Loaded(null), result)
        assertNotEquals(FloatingReminderHistoryResult.TimedOut, result)
    }

    @Test fun cancellingTheCallerIsNotConvertedIntoARetryableTimeout() = runTest {
        var delivered = false
        val job = async {
            loadFloatingReminderHistory { awaitCancellation() }
            delivered = true
        }
        runCurrent()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(delivered)
    }

    @Test fun databaseErrorsReachTheExistingFailureRetryHandler() = runTest {
        val failure = IllegalStateException("database unavailable")
        try {
            loadFloatingReminderHistory { throw failure }
            fail("Database failure must not be treated as empty history")
        } catch (error: IllegalStateException) {
            assertEquals(failure.message, error.message)
        }
    }
}
