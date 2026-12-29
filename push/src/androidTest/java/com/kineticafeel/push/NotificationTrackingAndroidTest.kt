package com.kineticafeel.push

import android.app.Application
import android.app.Notification
import android.content.Intent
import android.os.BadParcelableException
import android.os.Bundle
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class NotificationTrackingAndroidTest {
    private val events = mutableListOf<Pair<String, Map<String, Any>>>()

    @Before fun setup() {
        NotificationTracking.reporter = PushReporter.NONE
        NotificationTracking.appEntered()
        NotificationTracking.reporter = PushReporter { event, fields -> events += event to fields }
    }

    @After fun cleanup() {
        NotificationTracking.reporter = PushReporter.NONE
        NotificationTracking.appEntered()
        NotificationTracking.residentHidden(4201)
    }

    @Test fun openIntentKeepsDisplayedMetadataAndIsConsumedOnce() {
        val metadata = NotificationTrackingValues(3, priority = "high", eventId = "reward_v1", title = "Original title", text = "Original body")
        val intent = Intent().apply {
            putExtra(PushNotificationRenderer.EXTRA_PUSH_ID, "analytics-test")
            putExtra(PushNotificationRenderer.EXTRA_PUSH_TYPE, PushTypeIds.CHECK_IN)
            putExtra(PushNotificationRenderer.EXTRA_PUSH_DESTINATION, PushDestination.TASKS.wire)
            NotificationTracking.attach(this, metadata)
        }
        assertEquals(metadata, NotificationTracking.read(intent))
        assertNotNull(PushCenter.consumeOpenIntent(intent))
        assertNull(PushCenter.consumeOpenIntent(intent))
        assertNull(NotificationTracking.read(intent))
        assertEquals(listOf(NotificationTracking.CLICK), events.map { it.first })
        NotificationTracking.appEntered()
        NotificationTracking.appEntered()
        assertEquals(listOf(NotificationTracking.CLICK, NotificationTracking.ENTER), events.map { it.first })
        assertEquals(metadata.properties(), events.last().second)
    }

    @Test fun residentRefreshDoesNotDuplicateImpressionsButRedisplayDoes() {
        val notification = Notification().apply {
            extras = Bundle().apply {
                putCharSequence(Notification.EXTRA_TITLE, "Drama")
                putCharSequence(Notification.EXTRA_TEXT, "Episode 1")
            }
        }
        NotificationTracking.residentShown(4201, notification)
        NotificationTracking.residentShown(4201, notification)
        assertEquals(1, events.size)
        NotificationTracking.residentHidden(4201)
        NotificationTracking.residentShown(4201, notification)
        assertEquals(2, events.size)
        notification.extras.putCharSequence(Notification.EXTRA_TEXT, "Episode 2")
        NotificationTracking.residentShown(4201, notification)
        assertEquals(3, events.size)
        assertEquals("Episode 2", events.last().second["text"])
    }

    @Test fun brokenAnalyticsMetadataDoesNotStopOriginalRouteOrSingleConsumption() {
        val intent = object : Intent() {
            override fun getBundleExtra(name: String): Bundle? {
                throw BadParcelableException("analytics metadata cannot be decoded")
            }
        }
        assertOriginalRouteIsConsumedOnce(intent)
        NotificationTracking.appEntered()
        assertEquals(listOf(NotificationTracking.CLICK, NotificationTracking.ENTER), events.map { it.first })
        assertEquals(3, events.first().second["Notific_Type"])
        assertEquals("", events.first().second["title"])
    }

    @Test fun analyticsCleanupFailureDoesNotPreventBusinessExtrasFromBeingConsumed() {
        val intent = object : Intent() {
            override fun removeExtra(name: String) {
                if (name == "com.kineticafeel.push.extra.NOTIFIC_METADATA") {
                    throw BadParcelableException("analytics cleanup failed")
                }
                super.removeExtra(name)
            }
        }
        NotificationTracking.attach(intent, NotificationTrackingValues.resident("Original", "Text"))
        assertOriginalRouteIsConsumedOnce(intent)
        assertEquals("Original", events.single().second["title"])
    }

    @Test fun analyticsAttachmentFailureKeepsTheBusinessIntentUsable() {
        val intent = object : Intent() {
            override fun putExtra(name: String, value: Bundle?): Intent {
                throw BadParcelableException("analytics attachment failed")
            }
        }
        NotificationTracking.attach(intent, NotificationTrackingValues.resident("Title", "Text"))
        assertOriginalRouteIsConsumedOnce(intent)
    }

    @Test fun unreadableResidentTextFallsBackWithoutInterruptingPlaybackCaller() {
        val notification = Notification().apply {
            extras = Bundle().apply {
                putCharSequence(Notification.EXTRA_TITLE, object : CharSequence {
                    override val length = 1
                    override fun get(index: Int) = 'x'
                    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = this
                    override fun toString(): String = error("cannot read display text")
                })
            }
        }
        assertEquals(NotificationTrackingValues.resident("", ""), NotificationTracking.residentValues(notification))
        NotificationTracking.residentShown(4201, notification)
        assertEquals(NotificationTracking.SHOW, events.single().first)
    }

    @Test fun lifecycleRegistrationFailureIsIsolatedAndCanRetry() {
        val application = object : Application() {
            var attempts = 0
            override fun getApplicationContext() = this
            override fun registerActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks) {
                attempts++
                if (attempts == 1) error("registration failed")
            }
        }
        NotificationTracking.install(application, PushReporter.NONE)
        NotificationTracking.install(application, PushReporter.NONE)
        assertEquals(2, application.attempts)
    }

    private fun assertOriginalRouteIsConsumedOnce(intent: Intent) {
        intent.putExtra(PushNotificationRenderer.EXTRA_PUSH_ID, "original-id")
        intent.putExtra(PushNotificationRenderer.EXTRA_PUSH_TYPE, PushTypeIds.CHECK_IN)
        intent.putExtra(PushNotificationRenderer.EXTRA_PUSH_DESTINATION, PushDestination.TASKS.wire)
        intent.putExtra(PushNotificationRenderer.EXTRA_PUSH_TRIGGER, PushTriggerSource.FCM.name)
        assertEquals(PushOpen("original-id", PushTypeIds.CHECK_IN, PushDestination.TASKS), PushCenter.consumeOpenIntent(intent))
        assertFalse(intent.hasExtra(PushNotificationRenderer.EXTRA_PUSH_ID))
        assertFalse(intent.hasExtra(PushNotificationRenderer.EXTRA_PUSH_DESTINATION))
        assertNull(PushCenter.consumeOpenIntent(intent))
    }

}
