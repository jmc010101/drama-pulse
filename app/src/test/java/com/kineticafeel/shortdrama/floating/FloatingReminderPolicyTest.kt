package com.kineticafeel.shortdrama.floating

import org.junit.Assert.*
import org.junit.Test

class FloatingReminderPolicyTest {
    @Test fun `delivered alarm can show immediately on an already unlocked screen`() {
        val plan = FloatingReminderTriggerState(dueAt = 100).onAlarm(100, 100)
        assertTrue(plan.ready)
        assertTrue(floatingReminderDue(plan.dueAt, 100, false, true, false, 0, 500))
    }

    @Test fun `elapsed deadline and unlocked screen still require alarm delivery`() {
        val plan = FloatingReminderTriggerState(dueAt = 100)
        assertTrue(floatingReminderDue(plan.dueAt, 200, false, true, false, 0, 500))
        assertFalse(plan.ready)
    }

    @Test fun `old and premature alarm callbacks do not satisfy current plan`() {
        val plan = FloatingReminderTriggerState(dueAt = 200)
        assertEquals(plan, plan.onAlarm(100, 300))
        assertEquals(plan, plan.onAlarm(200, 199))
        assertFalse(plan.ready)
    }

    @Test fun `cancellation ignores later alarm callbacks`() {
        val cancelled = FloatingReminderTriggerState()
        assertEquals(cancelled, cancelled.onAlarm(100, 200))
        assertFalse(cancelled.ready)
    }

    @Test fun `new background plan does not inherit previous alarm delivery`() {
        val previous = FloatingReminderTriggerState(100).onAlarm(100, 100)
        assertTrue(previous.ready)
        val next = FloatingReminderTriggerState(200)
        assertFalse(next.alarmReceived)
        assertFalse(next.onAlarm(100, 200).ready)
    }

    @Test fun `alarm delivered while locked remains ready when unlocked later`() {
        val plan = FloatingReminderTriggerState(100).onAlarm(100, 100)
        assertTrue(plan.ready)
        assertFalse(floatingReminderDue(plan.dueAt, 100, false, true, true, 0, 500))
        val restored = FloatingReminderTriggerState(plan.dueAt, plan.alarmReceived)
        assertTrue(restored.ready)
        assertTrue(floatingReminderDue(restored.dueAt, 200, false, true, false, 0, 600))
    }

    @Test fun `only actual pip blocks an enabled authorized non playback session`() {
        assertTrue(floatingReminderEligible(true, true, false, false))
        assertFalse(floatingReminderEligible(false, true, false, false))
        assertFalse(floatingReminderEligible(true, false, false, false))
        assertFalse(floatingReminderEligible(true, true, true, false))
        assertFalse(floatingReminderEligible(true, true, false, true))
    }

    @Test fun `visible pip without process stop never starts a plan`() {
        val state = FloatingReminderBackgroundState(true)
        state.updatePip(true)
        assertNull(state.takeReadyStart())
        state.updatePip(false)
        assertNull(state.takeReadyStart())
    }

    @Test fun `pip exit after process stop consumes original background time once`() {
        val state = FloatingReminderBackgroundState(true)
        state.updatePip(true)
        state.onStop(1_000, 500)
        assertNull(state.takeReadyStart())
        state.updatePip(false)
        assertEquals(FloatingReminderBackgroundState.Start(1_000, 500), state.takeReadyStart())
        assertNull(state.takeReadyStart())
    }

    @Test fun `pip exit before process stop schedules only after stop`() {
        val state = FloatingReminderBackgroundState(true)
        state.updatePip(true)
        state.updatePip(false)
        assertNull(state.takeReadyStart())
        state.onStop(1_000, 500)
        assertEquals(FloatingReminderBackgroundState.Start(1_000, 500), state.takeReadyStart())
        assertNull(state.takeReadyStart())
    }

    @Test fun `returning to app clears stop waiting for pip exit`() {
        val state = FloatingReminderBackgroundState(true)
        state.updatePip(true)
        state.onStop(1_000, 500)
        state.onStart()
        state.updatePip(false)
        assertNull(state.takeReadyStart())
        state.onStop(2_000, 1_500)
        assertEquals(FloatingReminderBackgroundState.Start(2_000, 1_500), state.takeReadyStart())
    }

    @Test fun `deadline requires background interactive unlocked and cooldown expiry`() {
        assertTrue(floatingReminderDue(100, 100, false, true, false, 500, 500))
        assertFalse(floatingReminderDue(100, 99, false, true, false, 500, 500))
        assertFalse(floatingReminderDue(100, 100, true, true, false, 500, 500))
        assertFalse(floatingReminderDue(100, 100, false, false, false, 500, 500))
        assertFalse(floatingReminderDue(100, 100, false, true, true, 500, 500))
        assertFalse(floatingReminderDue(100, 100, false, true, false, 501, 500))
    }

    @Test fun `cancelled plan never fires even if a stale alarm arrives`() {
        assertFalse(floatingReminderDue(0, 10_000, false, true, false, 0, 500))
    }

    @Test fun `unlock after original deadline can show immediately`() {
        assertFalse(floatingReminderDue(100, 200, false, true, true, 0, 500))
        assertTrue(floatingReminderDue(100, 201, false, true, false, 0, 501))
    }

    @Test fun `first two rejections cool down for a day and third for seven days`() {
        val first = FloatingReminderCooldown().dismiss(100)
        assertEquals(FloatingReminderCooldown(1, 100 + FLOATING_DAY_MS), first)
        val second = first.dismiss(first.until)
        assertEquals(2, second.dismissals)
        assertEquals(first.until + FLOATING_DAY_MS, second.until)
        val third = second.dismiss(second.until)
        assertEquals(second.until + 7 * FLOATING_DAY_MS, third.until)
        assertEquals(0, third.dismissals)
        assertEquals(1, third.dismiss(third.until).dismissals)
    }

    @Test fun `continue watching breaks consecutive rejections`() {
        val previous = FloatingReminderCooldown().dismiss(1).dismiss(FLOATING_DAY_MS + 1)
        assertEquals(2, previous.dismissals)
        val reset = FloatingReminderCooldown()
        assertEquals(1, reset.dismiss(previous.until).dismissals)
        assertEquals(previous.until + FLOATING_DAY_MS, reset.dismiss(previous.until).until)
    }
    @Test fun `lock during database read waits and unlock resumes the same delivered plan`() {
        val plan = FloatingReminderTriggerState(100, true, "schedule", "reminder", 10, 110)
        assertEquals(FloatingReminderAfterRead.WAIT_FOR_SCREEN,
            floatingReminderAfterRead(plan, plan, false, true, true, true))
        assertEquals(FloatingReminderAfterRead.WAIT_FOR_SCREEN,
            floatingReminderAfterRead(plan, plan, false, true, false, true))
        val restored = plan.copy()
        assertEquals(FloatingReminderAfterRead.SHOW,
            floatingReminderAfterRead(plan, restored, false, true, true, false))
    }

    @Test fun `returning foreground or replacing plan while reading must not rearm old work`() {
        val plan = FloatingReminderTriggerState(100, true, "old")
        assertEquals(FloatingReminderAfterRead.OBSOLETE,
            floatingReminderAfterRead(plan, plan, true, true, false, true))
        assertEquals(FloatingReminderAfterRead.OBSOLETE,
            floatingReminderAfterRead(plan, FloatingReminderTriggerState(), false, true, false, true))
        assertEquals(FloatingReminderAfterRead.OBSOLETE,
            floatingReminderAfterRead(plan, plan.copy(scheduleId = "new"), false, true, false, true))
    }

    @Test fun `revoked eligibility while reading cancels even if the screen also locks`() {
        val plan = FloatingReminderTriggerState(100, true, "schedule")
        assertEquals(FloatingReminderAfterRead.CANCEL,
            floatingReminderAfterRead(plan, plan, false, false, false, true))
    }

}
