package com.kineticafeel.shortdrama.config

import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ColdSplashConfigTest {
    @Test fun `remote config only controls first startup across process restarts`() = runTest {
        for (firstEnabled in listOf(false, true)) {
            val preferences = FakeSharedPreferences()
            val firstStore = ColdSplashStartupStore(preferences)
            val first = ColdSplashState(true, firstStore::consumeFirstStartup)
            first.complete(firstEnabled, firstEnabled.toString())
            assertEquals(
                ColdSplashDecision(firstEnabled, true, raw = firstEnabled.toString(), isFirstStartup = true),
                first.resolveForStartup(),
            )

            val nextStore = ColdSplashStartupStore(preferences)
            val next = ColdSplashState(false, nextStore::consumeFirstStartup, initialRaw = "false")
            val start = testScheduler.currentTime
            assertEquals(
                ColdSplashDecision(true, false, raw = "false", isFirstStartup = false),
                next.resolveForStartup(),
            )
            assertEquals(start, testScheduler.currentTime)
            next.complete(false)
            assertTrue(next.resolveForStartup().enabled)
        }
    }

    @Test fun `offline first startup still consumes first startup`() = runTest {
        val preferences = FakeSharedPreferences()
        val firstStore = ColdSplashStartupStore(preferences)
        assertFalse(ColdSplashState(false, firstStore::consumeFirstStartup).resolveForStartup().enabled)
        val nextStore = ColdSplashStartupStore(preferences)
        assertTrue(ColdSplashState(false, nextStore::consumeFirstStartup).resolveForStartup().enabled)
        assertEquals(1_500L, testScheduler.currentTime)
    }

    @Test fun `cancelled first startup does not defer switch to next launch`() = runTest {
        val preferences = FakeSharedPreferences()
        val firstStore = ColdSplashStartupStore(preferences)
        val first = async { ColdSplashState(false, firstStore::consumeFirstStartup).resolveForStartup() }
        runCurrent()
        first.cancel()
        first.join()
        val nextStore = ColdSplashStartupStore(preferences)
        assertTrue(ColdSplashState(false, nextStore::consumeFirstStartup).resolveForStartup().enabled)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test fun `existing installs bypass switch after upgrade`() = runTest {
        val preferences = FakeSharedPreferences()
        val store = ColdSplashStartupStore(preferences, hasLaunchedBefore = true)
        val state = ColdSplashState(false, store::consumeFirstStartup)
        state.complete(false)
        assertTrue(state.resolveForStartup().enabled)
        assertFalse(ColdSplashStartupStore(preferences).consumeFirstStartup())
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test fun `missing or malformed config preserves enabled default`() {
        listOf("", " ", "null", "1", "0", "invalid", "{}").forEach {
            assertTrue(it, ColdSplashConfig.parse(it))
        }
    }

    @Test fun `explicit false disables while true enables`() {
        assertFalse(ColdSplashConfig.parse("false"))
        assertFalse(ColdSplashConfig.parse(" FALSE "))
        assertTrue(ColdSplashConfig.parse("true"))
        assertTrue(ColdSplashConfig.parse(" TRUE "))
    }

    @Test fun `first install honors online false arriving within startup window`() = runTest {
        val state = ColdSplashState(initialEnabled = true)
        val result = async { state.resolveForStartup() }
        runCurrent()
        advanceTimeBy(500)
        state.complete(false, " FALSE ")
        assertEquals(ColdSplashDecision(false, true, raw = " FALSE "), result.await())
    }

    @Test fun `offline startup is bounded and preserves activated value`() = runTest {
        for (cached in listOf(true, false)) {
            val start = testScheduler.currentTime
            val result = ColdSplashState(cached).resolveForStartup()
            assertEquals(ColdSplashDecision(cached, false), result)
            assertEquals(1_500L, testScheduler.currentTime - start)
        }
    }

    @Test fun `late update does not change returned startup decision`() = runTest {
        val state = ColdSplashState(initialEnabled = false)
        val decided = state.resolveForStartup()
        state.complete(true)
        assertFalse(decided.enabled)
        assertEquals(ColdSplashDecision(true, true), state.resolveForStartup())
    }

    @Test fun `already loaded config does not delay startup`() = runTest {
        val state = ColdSplashState(initialEnabled = true)
        state.complete(false)
        assertEquals(ColdSplashDecision(false, true), state.resolveForStartup())
        assertEquals(0L, testScheduler.currentTime)
    }
}
