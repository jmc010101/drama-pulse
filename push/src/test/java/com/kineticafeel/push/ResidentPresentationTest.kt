package com.kineticafeel.push

import org.junit.Assert.assertEquals
import org.junit.Test

class ResidentPresentationTest {
    @Test fun timelineHandlesUnknownDurationAndBounds() {
        assertEquals(0, residentProgress(100, -1))
        assertEquals(0, residentProgress(-10, 100))
        assertEquals(500, residentProgress(50, 100))
        assertEquals(1000, residentProgress(120, 100))
        assertEquals(500, residentProgress(3_000_000_000, 6_000_000_000))
    }
    @Test fun timeSupportsShortClipsAndLongVideos() {
        assertEquals("00:00", formatResidentTime(-1))
        assertEquals("00:28", formatResidentTime(28_999))
        assertEquals("02:32", formatResidentTime(152_000))
        assertEquals("1:02:03", formatResidentTime(3_723_000))
    }
}
