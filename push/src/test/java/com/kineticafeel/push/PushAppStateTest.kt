package com.kineticafeel.push

import org.junit.Assert.assertEquals
import org.junit.Test

class PushAppStateTest {
    @Test
    fun `foreground wins once process is visible`() {
        assertEquals("foreground", resolvePushAppState(foreground = true, hasEnteredForeground = true))
    }

    @Test
    fun `previously visible process is backgrounded`() {
        assertEquals("background", resolvePushAppState(foreground = false, hasEnteredForeground = true))
    }

    @Test
    fun `process started by notification or FCM is killed state`() {
        assertEquals("killed", resolvePushAppState(foreground = false, hasEnteredForeground = false))
    }
}
