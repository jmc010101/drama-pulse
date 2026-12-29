package com.kineticafeel.push

import org.junit.Assert.*
import org.junit.Test

class ResidentServiceStateTest {
    @Test fun taskRemovalKeepsOnlyTheCurrentProgressSession() {
        val state = ResidentServiceState<String>()
        assertFalse(state.keepAfterTaskRemoved())
        state.set(ResidentServiceMode.PLAYBACK, "episode")
        assertFalse(state.keepAfterTaskRemoved())
        state.set(ResidentServiceMode.PROGRESS, "withdrawal")
        assertTrue(state.keepAfterTaskRemoved())
        state.clear(ResidentServiceMode.PLAYBACK)
        assertTrue(state.keepAfterTaskRemoved())
        state.set(ResidentServiceMode.PLAYBACK, "another episode")
        assertFalse(state.keepAfterTaskRemoved())
        state.set(ResidentServiceMode.PROGRESS, "withdrawal")
        state.clear(ResidentServiceMode.PROGRESS)
        assertFalse(state.keepAfterTaskRemoved())
    }

    @Test fun latePlaybackCleanupCannotStopProgressService() {
        val state = ResidentServiceState<String>()
        state.set(ResidentServiceMode.PLAYBACK, "episode")
        assertTrue(state.needsPlaybackTimeout(isPlaying = false))
        state.set(ResidentServiceMode.PROGRESS, "withdrawal")
        assertFalse(state.clear(ResidentServiceMode.PLAYBACK))
        assertEquals("withdrawal", state.content?.notification)
        assertEquals(4202, state.content?.mode?.notificationId)
        assertFalse(state.needsPlaybackTimeout(isPlaying = false))
        assertFalse(state.needsPlaybackTimeout(isPlaying = true))
        assertTrue(state.clear(ResidentServiceMode.PROGRESS))
        assertNull(state.content)
    }

    @Test fun lateProgressCleanupCannotStopPlaybackService() {
        val state = ResidentServiceState<String>()
        state.set(ResidentServiceMode.PROGRESS, "withdrawal")
        state.set(ResidentServiceMode.PLAYBACK, "episode")
        assertFalse(state.clear(ResidentServiceMode.PROGRESS))
        assertEquals(4201, state.content?.mode?.notificationId)
        assertFalse(state.needsPlaybackTimeout(isPlaying = true))
        assertTrue(state.needsPlaybackTimeout(isPlaying = false))
        assertTrue(state.clear(ResidentServiceMode.PLAYBACK))
        assertFalse(state.needsPlaybackTimeout(isPlaying = false))
    }

    @Test fun progressRefreshKeepsItsModeUntilExplicitlyHidden() {
        val state = ResidentServiceState<String>()
        state.set(ResidentServiceMode.PROGRESS, "balance 1")
        state.set(ResidentServiceMode.PROGRESS, "balance 2")
        assertEquals("balance 2", state.content?.notification)
        assertFalse(state.needsPlaybackTimeout(isPlaying = false))
        assertTrue(state.clear(ResidentServiceMode.PROGRESS))
        assertFalse(state.clear(ResidentServiceMode.PROGRESS))
        state.set(ResidentServiceMode.PROGRESS, "next background")
        assertEquals(ResidentServiceMode.PROGRESS, state.content?.mode)
    }
}
