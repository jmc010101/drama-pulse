package net.corekit.metrics.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AdDisplayTrackingTest {
    @Test fun revenueKeepsBillFieldsInEitherCallbackOrder() = runBlocking {
        for (position in listOf("INT_WATCH_ADS_EARN", "RV_WATCH_ADS_EARN_DOUBLE")) {
            for (revenueFirst in listOf(true, false)) {
                val session = "$position-$revenueFirst"
                val attempt = AdDisplayAttempt(position, "click-$session")
                val event = mapOf("position" to position, "session_id" to session)
                val revenue = event + mapOf("value" to 0.0123, "currency" to "USD", "ad_unique_id" to "unit-1")
                val enriched = AdDisplayTracking.track(attempt) {
                    withContext(Dispatchers.Default) { AdDisplayTracking.prepareThinkingEvent("ad_position", event) }
                }
                assertEquals(attempt.actionId, enriched["action_id"])

                fun checkRevenue() {
                    val result = AdDisplayTracking.prepareThinkingEvent("ad_impression", revenue)
                    assertEquals(revenue + ("action_id" to attempt.actionId), result)
                }

                if (revenueFirst) checkRevenue()
                assertNull(attempt.impressionSessionId)
                assertSame(event, AdDisplayTracking.prepareThinkingEvent("ad_sdk_impression", event))
                assertEquals(session, attempt.impressionSessionId)
                if (!revenueFirst) checkRevenue()
            }
        }
    }

    @Test fun onlyTheFirstMatchingSdkExposureConfirmsDisplay() = runBlocking {
        val attempt = AdDisplayAttempt("INT_WATCH_ADS_EARN", "coin-click")
        val first = mapOf("position" to attempt.position, "session_id" to "first-session")
        val second = first + ("session_id" to "second-session")
        AdDisplayTracking.track(attempt) {
            AdDisplayTracking.prepareThinkingEvent("ad_position", first)
            AdDisplayTracking.prepareThinkingEvent("ad_position", second)
        }
        AdDisplayTracking.prepareThinkingEvent("ad_close", first)
        AdDisplayTracking.prepareThinkingEvent("ad_sdk_impression", first + ("position" to "INT_REWARD"))
        assertNull(attempt.impressionSessionId)

        AdDisplayTracking.prepareThinkingEvent("ad_sdk_impression", first)
        AdDisplayTracking.prepareThinkingEvent("ad_sdk_impression", second)
        assertEquals("first-session", attempt.impressionSessionId)
    }

    @Test fun unrelatedOrIncompleteRevenueIsPassedThroughUnchanged() = runBlocking {
        val attempt = AdDisplayAttempt("INT_WATCH_ADS_EARN", "other-click")
        val event = mapOf("position" to attempt.position, "session_id" to "tracked-session")
        val other = mapOf("position" to "INT_REWARD", "session_id" to "unrelated-session")
        AdDisplayTracking.track(attempt) {
            AdDisplayTracking.prepareThinkingEvent("ad_position", event)
            assertSame(other, AdDisplayTracking.prepareThinkingEvent("ad_position", other))
        }
        for (data in listOf(other, event - "position", event - "session_id", event + ("position" to "INT_REWARD"))) {
            val revenue = data + ("value" to 0.0)
            assertSame(revenue, AdDisplayTracking.prepareThinkingEvent("ad_impression", revenue))
        }
        assertNull(attempt.impressionSessionId)
    }

    @Test fun detachedSinkBindsEachActionToItsOwnSessionAndRestoresRevenueFields() = runBlocking {
        val position = "RV_WATCH_ADS_EARN_DOUBLE"
        val first = AdDisplayAttempt(position, "task-1")
        val second = AdDisplayAttempt(position, "task-2")
        val captured = AdDisplayTracking.track(first) { AdDisplayTracking.capture(position) }
        assertNull(AdDisplayTracking.capture(position))
        val fields = mapOf("position" to position, "session_id" to "detached-one")
        val other = fields + ("session_id" to "detached-two")
        withContext(Dispatchers.IO) {
            assertEquals("task-1", AdDisplayTracking.bindPosition(captured, fields)["action_id"])
            AdDisplayTracking.bindPosition(second, other)
            AdDisplayTracking.confirmPlatformImpression("detached-one", "wrong-position")
            assertNull(first.impressionSessionId)
            AdDisplayTracking.confirmPlatformImpression("detached-one", position)
            assertEquals("detached-one", first.impressionSessionId)
            assertNull(second.impressionSessionId)
            val payload = fields + ("value" to 0.007)
            assertEquals(payload + ("action_id" to "task-1"),
                AdDisplayTracking.prepareThinkingEvent("ad_impression", payload))
            assertEquals("task-2", AdDisplayTracking.prepareThinkingEvent("ad_impression", other)["action_id"])
        }
    }
}
