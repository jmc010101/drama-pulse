package com.kineticafeel.shortdrama.config

import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingRemindersConfigTest {
    @Test fun `missing or malformed config preserves enabled default`() {
        listOf("", " ", "null", "1", "0", "invalid", "{}").forEach {
            assertTrue(it, FloatingRemindersConfig.parse(it))
        }
    }

    @Test fun `explicit false disables while true enables`() {
        assertFalse(FloatingRemindersConfig.parse("false"))
        assertFalse(FloatingRemindersConfig.parse(" FALSE "))
        assertTrue(FloatingRemindersConfig.parse("true"))
        assertTrue(FloatingRemindersConfig.parse(" TRUE "))
    }

    @Test fun `first install honors online false arriving within startup window`() = runTest {
        val state = FloatingRemindersState(initialEnabled = true)
        val result = async { state.resolveForStartup() }
        runCurrent()
        advanceTimeBy(500)
        state.complete(false)
        assertEquals(FloatingRemindersDecision(false, true), result.await())
    }

    @Test fun `offline startup is bounded and preserves activated value`() = runTest {
        for (cached in listOf(true, false)) {
            val start = testScheduler.currentTime
            val result = FloatingRemindersState(cached).resolveForStartup()
            assertEquals(FloatingRemindersDecision(cached, false), result)
            assertEquals(1_500L, testScheduler.currentTime - start)
        }
    }

    @Test fun `late update does not change returned startup decision`() = runTest {
        val state = FloatingRemindersState(initialEnabled = false)
        val decided = state.resolveForStartup()
        state.complete(true)
        assertFalse(decided.enabled)
        assertEquals(FloatingRemindersDecision(true, true), state.resolveForStartup())
    }

    @Test fun `already loaded config does not delay startup`() = runTest {
        val state = FloatingRemindersState(initialEnabled = true)
        state.complete(false)
        assertEquals(FloatingRemindersDecision(false, true), state.resolveForStartup())
        assertEquals(0L, testScheduler.currentTime)
    }
}
