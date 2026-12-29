package com.kineticafeel.shortdrama.floating

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingReminderButtonTimingTest {
    @Test fun `sweep hands off to icon before label starts`() {
        assertEquals(0f, FloatingReminderButtonTiming.iconLift(450f), 0f)
        assertTrue(FloatingReminderButtonTiming.iconLift(600f) > 0f)
        assertEquals(0f, FloatingReminderButtonTiming.characterLift(600f, 0, 16), 0f)
        assertTrue(FloatingReminderButtonTiming.characterLift(660f, 0, 16) > 0f)
        assertEquals(0f, FloatingReminderButtonTiming.characterLift(660f, 1, 16), 0f)
    }

    @Test fun `short and long labels finish before the quiet tail`() {
        for (count in listOf(1, 4, 16, 80)) {
            for (time in listOf(1161f, 1250f, 1400f)) {
                assertEquals(0f, FloatingReminderButtonTiming.iconLift(time), 0f)
                repeat(count) { index ->
                    assertEquals(0f, FloatingReminderButtonTiming.characterLift(time, index, count), 0f)
                }
            }
        }
    }

    @Test fun `every character has one bounded hop and returns to rest`() {
        for (count in listOf(1, 4, 16, 80)) {
            repeat(count) { index ->
                val values = (0..1400 step 5).map {
                    FloatingReminderButtonTiming.characterLift(it.toFloat(), index, count)
                }
                assertTrue(values.all { it in 0f..1f })
                assertTrue(values.max() > 0.99f)
                assertEquals(0f, values.first(), 0f)
                assertEquals(0f, values.last(), 0f)
            }
        }
    }

    @Test fun `empty or invalid character positions remain still`() {
        assertEquals(0f, FloatingReminderButtonTiming.characterLift(740f, 0, 0), 0f)
        assertEquals(0f, FloatingReminderButtonTiming.characterLift(740f, -1, 16), 0f)
        assertEquals(0f, FloatingReminderButtonTiming.characterLift(740f, 16, 16), 0f)
    }
}
