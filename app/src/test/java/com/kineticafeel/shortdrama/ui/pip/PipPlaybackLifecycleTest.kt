package com.kineticafeel.shortdrama.ui.pip

import org.junit.Assert.*
import org.junit.Test

class PipPlaybackLifecycleTest {
    @Test fun `closing pip pauses when stop arrives before mode exit`() {
        val state = PipPlaybackLifecycle(false)
        state.onModeChanged(true, resumed = false)
        assertTrue(state.shouldPauseOnStop(inPip = true))
    }

    @Test fun `closing pip pauses when mode exit arrives before stop`() {
        val state = PipPlaybackLifecycle(true)
        state.onModeChanged(false, resumed = false)
        assertTrue(state.shouldPauseOnStop(inPip = false))
    }

    @Test fun `fullscreen resume clears old pip session before next ordinary background`() {
        val state = PipPlaybackLifecycle(true)
        state.onModeChanged(false, resumed = false)
        state.onResume(inPip = false)
        assertFalse(state.shouldPauseOnStop(inPip = false))
    }

    @Test fun `mode exit after fullscreen resume also clears old session`() {
        val state = PipPlaybackLifecycle(true)
        state.onResume(inPip = true)
        state.onModeChanged(false, resumed = true)
        assertFalse(state.shouldPauseOnStop(inPip = false))
    }

    @Test fun `ordinary background can still try pip or resident playback`() {
        assertFalse(PipPlaybackLifecycle(false).shouldPauseOnStop(inPip = false))
        assertTrue(PipPlaybackLifecycle(false).shouldPauseOnStop(inPip = true))
    }
}
