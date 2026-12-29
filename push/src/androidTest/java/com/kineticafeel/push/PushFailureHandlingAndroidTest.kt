package com.kineticafeel.push

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PushFailureHandlingAndroidTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun wrongTypedCachesFallBackToBundledConfigs() {
        val prefs = context.getSharedPreferences("push_config_cache", 0)
        val marketing = context.getSharedPreferences("cash_out_marketing_config", 0)
        prefs.edit().clear().putInt("global_json", 1).putBoolean("policy_json", false)
            .putLong("content_json", 2L).commit()
        marketing.edit().clear().putBoolean("content_json", true).commit()
        try {
            val bundle = PushConfigRepository(context).snapshot()
            assertEquals(15L, bundle.global.timer.serviceTimerIntervalMinutes)
            assertEquals(5L, bundle.global.minPushGapMinutes)
            assertTrue(bundle.policy.types.containsKey(PushTypeIds.CHECK_IN))
            assertFalse(prefs.contains("global_json"))
            assertFalse(prefs.contains("policy_json"))
            assertFalse(prefs.contains("content_json"))
            assertNotNull(CashOutMarketingConfigRepository(context, PushDebugLogger("test")).snapshot())
            assertFalse(marketing.contains("content_json"))
        } finally {
            prefs.edit().clear().commit()
            marketing.edit().clear().commit()
        }
    }

    @Test fun cancellingRemoteReadDoesNotReadOrApplyRemainingConfigs() = runBlocking {
        val repo = PushConfigRepository(context)
        val before = repo.snapshot()
        val cancellation = CancellationException("shutdown")
        var readPolicy = false
        try {
            repo.refreshRemote(object : PushRemoteConfigProvider {
                override suspend fun contentJson(): String? = throw cancellation
                override suspend fun policyJson(): String? { readPolicy = true; return null }
            })
            fail("Cancellation must escape")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
        assertFalse(readPolicy)
        assertSame(before, repo.snapshot())
    }

    @Test fun notificationPreparationFailureIsContainedBeforeNotify() {
        var requested = false
        val renderer = PushNotificationRenderer(context,
            PushInstallOptions(launchActivityClassName = "android.app.Activity"),
            PushAssetResolver { requested = true; throw IllegalStateException("asset failed") })
        val result = renderer.show(
            pushId = "failure-test", typeId = "check_in", slot = "check_in",
            destination = PushDestination.HOME, triggerSource = PushTriggerSource.APP_BACKGROUND,
            variant = "default", trackingValues = emptyMap(),
            contentType = PushContentType("reward_v1", "check_in", emptyMap()),
            copy = PushCopy("title", "body", "body", "view", "view"), badgeNumber = null,
            notificationTracking = NotificationTrackingValues(1, priority = "default", eventId = "reward_v1", title = "title", text = "body"),
        )
        assertTrue(requested)
        assertNull(result)
    }
}
