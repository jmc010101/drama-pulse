package com.kineticafeel.push

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class NotificationTrackingTest {
    private val events = mutableListOf<Pair<String, Map<String, Any>>>()
    private val values = NotificationTrackingValues(3, priority = "high", eventId = "reward_v1", title = "Reward", text = "Claim now")

    @Before fun setup() {
        NotificationTracking.reporter = PushReporter.NONE
        NotificationTracking.appEntered()
        NotificationTracking.reporter = PushReporter { event, fields -> events += event to fields }
    }

    @After fun cleanup() {
        NotificationTracking.reporter = PushReporter.NONE
        NotificationTracking.appEntered()
    }

    @Test fun `click does not count entry until resume and subsequent resumes do not duplicate`() {
        NotificationTracking.clicked(values, entersApp = true)
        assertEquals(listOf(NotificationTracking.CLICK), events.map { it.first })
        assertEquals(true, events.single().second["from_background"])
        NotificationTracking.appEntered()
        NotificationTracking.appEntered()
        assertEquals(listOf(NotificationTracking.CLICK, NotificationTracking.ENTER), events.map { it.first })
        assertEquals(values.properties(), events.last().second)
        assertFalse(events.last().second.containsKey("from_background"))
    }

    @Test fun `resident playback controls count clicks without entering app`() {
        val resident = NotificationTrackingValues.resident("Drama", "Episode 2")
        NotificationTracking.clicked(resident, entersApp = false)
        NotificationTracking.appEntered()
        assertEquals(1, events.size)
        assertEquals(4, events.single().second["Notific_Type"])
        assertEquals(2, events.single().second["Notific_Position"])
        assertEquals("permanent", events.single().second["event_id"])
    }

    @Test fun `failures use current business codes and distinguish notification types`() {
        for (reason in listOf("permission_denied", "notification_disabled", "channel_disabled", "disabled",
            "quiet_hours", "foreground", "daily_limit", "daily_disabled", "frequency_5m")) {
            for (type in listOf(1, 3, 4)) {
                NotificationTracking.failed(type, reason)
                assertEquals(NotificationTracking.SHOW_FAIL to mapOf("reason" to reason, "Notific_Type" to type), events.last())
            }
        }
        val count = events.size
        NotificationTracking.failed(3, "stage_already_sent")
        NotificationTracking.failed(1, "new_user_cooldown")
        assertEquals(count, events.size)
        NotificationTracking.failed(1, "foreground_changed_after_display")
        assertEquals("foreground", events.last().second["reason"])
    }

    @Test fun `analytics reporter failure cannot disrupt push flow`() {
        NotificationTracking.reporter = PushReporter { _, _ -> error("analytics unavailable") }
        NotificationTracking.clicked(values, entersApp = true)
        NotificationTracking.appEntered()
        NotificationTracking.shown(values)
        NotificationTracking.failed(3, "permission_denied")
    }
    @Test fun `stopped Activity remains background during restart until after new intent`() {
        val state = NotificationAppState()
        assertFalse(state.foreground)
        state.started()
        assertFalse(state.foreground)
        state.resumed()
        assertTrue(state.foreground)
        state.stopped()
        assertFalse(state.foreground)
        state.started() // onStart can run before onNewIntent on a warm notification open.
        assertFalse(state.foreground)
        state.resumed()
        assertTrue(state.foreground)
    }

    @Test fun `switching Activities or pausing under notification shade stays foreground`() {
        val state = NotificationAppState()
        state.started()
        state.resumed()
        state.started() // A second in-app Activity starts before the first stops.
        state.stopped()
        assertTrue(state.foreground)
        state.resumed()
        state.stopped()
        assertFalse(state.foreground)
    }

}
