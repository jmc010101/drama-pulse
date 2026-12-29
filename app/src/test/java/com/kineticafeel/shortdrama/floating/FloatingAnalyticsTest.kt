package com.kineticafeel.shortdrama.floating

import org.junit.Assert.*
import org.junit.Test

class FloatingAnalyticsTest {
    private val events = mutableListOf<Pair<String, Map<String, Any>>>()
    private val analytics = FloatingAnalytics { name, values -> events += name to values }

    @Test fun repeatedDrawsAndClickHaveOneExposureAndTheSameReminderId() {
        val reminder = FloatingReminderExposure("reminder-1", "plan-1", analytics)
        repeat(5) { reminder.shown() }
        reminder.click(FloatingClickTarget.BUTTON)
        assertEquals(listOf(
            "floating_reminder_show" to mapOf("reminder_id" to "reminder-1", "schedule_id" to "plan-1", "reminder_type" to "continue_watching"),
            "floating_reminder_click" to mapOf("reminder_id" to "reminder-1", "schedule_id" to "plan-1", "click_target" to "button"),
        ), events)
    }

    @Test fun clickBeforePostedDrawCallbackStillReportsShowFirstOnce() {
        val reminder = FloatingReminderExposure("reminder-2", "plan-2", analytics)
        reminder.click(FloatingClickTarget.CLOSE)
        reminder.shown()
        assertEquals(listOf("floating_reminder_show", "floating_reminder_click"), events.map { it.first })
        assertEquals("close", events.last().second["click_target"])
    }

    @Test fun eachRealClickAreaHasItsOwnWireValue() {
        val reminder = FloatingReminderExposure("reminder-3", "plan-3", analytics)
        FloatingClickTarget.entries.forEach(reminder::click)
        assertEquals(listOf("button", "card", "close"), events.drop(1).map { it.second["click_target"] })
    }

    @Test fun unshownReminderDoesNotProduceExposure() {
        FloatingReminderExposure("not-drawn", "plan-4", analytics)
        assertTrue(events.isEmpty())
    }

    @Test fun deliveredAndRecheckedPlanKeepsOriginalIdAndWallClockTimes() {
        val background = 1_791_893_600_000L
        val original = FloatingReminderTriggerState(100, false, "plan-1", "reminder-1", background, background + 1_800_000)
        analytics.schedule(original, "set", FloatingScheduleReason.APP_BACKGROUND, true)
        var pending = original.onAlarm(100, 100)
        repeat(4) { pending = pending.onAlarm(100, 200) }
        assertEquals(original.copy(alarmReceived = true), pending)
        analytics.schedule(pending, "cancel", FloatingScheduleReason.APP_FOREGROUND, true)
        assertEquals(2, events.size)
        assertEquals(mapOf(
            "schedule_id" to "plan-1", "action" to "set", "background_at" to background,
            "eligible_at" to background + 1_800_000, "reason" to "app_background", "result" to "success",
        ), events.first().second)
        assertEquals("plan-1", events.last().second["schedule_id"])
        assertEquals("app_foreground", events.last().second["reason"])
        assertEquals("cancel", events.last().second["action"])
    }

    @Test fun failedScheduleAndCancellationDoNotReportSuccess() {
        val plan = FloatingReminderTriggerState(scheduleId = "p")
        analytics.schedule(plan, "set", FloatingScheduleReason.APP_BACKGROUND, false)
        analytics.schedule(plan, "cancel", FloatingScheduleReason.PERMISSION_REVOKED, false)
        assertTrue(events.all { it.second["result"] == "fail" })
    }

    @Test fun preUpgradePlanDoesNotInventAnUnpairedCancellation() {
        analytics.schedule(FloatingReminderTriggerState(100), "cancel", FloatingScheduleReason.APP_FOREGROUND, true)
        assertTrue(events.isEmpty())
    }

    @Test fun persistedStageSuppressesRepeatedChecksEvenWithANewAnalyticsInstance() {
        val original = FloatingReminderTriggerState(dueAt = 100, scheduleId = "plan-1")
        val waiting = analytics.status(original, FloatingReminderStage.SCREEN_LOCKED)
        val restarted = FloatingAnalytics { name, values -> events += name to values }
        repeat(5) { assertEquals(waiting, restarted.status(waiting, FloatingReminderStage.SCREEN_LOCKED)) }
        assertEquals(1, events.size)
        assertEquals("waiting", events.single().second["status"])
        assertEquals("screen_locked", events.single().second["reason"])
        assertEquals(original.copy(lastReportedStage = "SCREEN_LOCKED"), waiting)
    }

    @Test fun failedAttemptAndSuccessfulRetryCanBeJoinedToTheOriginalSchedule() {
        var plan = FloatingReminderTriggerState(100, true, "plan-1", "reminder-1", 1_000, 2_000)
        analytics.schedule(plan, "set", FloatingScheduleReason.APP_BACKGROUND, true)
        listOf(FloatingReminderStage.READY, FloatingReminderStage.WINDOW_ADD_FAILED,
            FloatingReminderStage.READY, FloatingReminderStage.RENDER_PENDING).forEach {
            plan = analytics.status(plan, it)
        }
        val exposure = FloatingReminderExposure(plan.reminderId, plan.scheduleId, analytics)
        // Runtime clears the persisted plan after exposure; clicks must retain its original ID.
        exposure.shown()
        plan = FloatingReminderTriggerState()
        exposure.click(FloatingClickTarget.CARD)
        assertEquals(0L, plan.dueAt)
        assertTrue(events.all { it.second["schedule_id"] == "plan-1" })
        assertEquals(listOf("ready", "retrying", "ready", "waiting"),
            events.filter { it.first == "floating_reminder_status" }.map { it.second["status"] })
        assertEquals(1, events.count { it.first == "floating_reminder_show" })
    }

    @Test fun aNewPlanWithTheSameWaitReasonIsNotDeduplicatedAgainstThePreviousPlan() {
        analytics.status(FloatingReminderTriggerState(dueAt = 100, scheduleId = "first"), FloatingReminderStage.SCREEN_OFF)
        analytics.status(FloatingReminderTriggerState(dueAt = 200, scheduleId = "second"), FloatingReminderStage.SCREEN_OFF)
        assertEquals(listOf("first", "second"), events.map { it.second["schedule_id"] })
    }

    @Test fun clearedAndLegacyPlansDoNotProduceOrphanStatuses() {
        analytics.status(FloatingReminderTriggerState(), FloatingReminderStage.READY)
        analytics.status(FloatingReminderTriggerState(dueAt = 100), FloatingReminderStage.READY)
        assertTrue(events.isEmpty())
        FloatingReminderExposure("legacy-reminder", "", analytics).click(FloatingClickTarget.CLOSE)
        assertEquals(listOf("floating_reminder_show", "floating_reminder_click"), events.map { it.first })
        assertTrue(events.none { it.second.containsKey("schedule_id") })
    }
}
