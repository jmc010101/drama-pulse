package com.kineticafeel.shortdrama

import com.kineticafeel.push.PushTypeIds
import com.kineticafeel.shortdrama.ad.AppOpenHotStartSuppression
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppOpenHotStartSuppressionTest {
    @Test
    fun onlyCheckInPushSuppressesHotStartAppOpen() {
        assertTrue(shouldSuppressHotStartAppOpenForPush(PushTypeIds.CHECK_IN))
        assertFalse(shouldSuppressHotStartAppOpenForPush(PushTypeIds.TREASURE_CHEST))
        assertFalse(shouldSuppressHotStartAppOpenForPush(PushTypeIds.NEW_EPISODES))
    }

    @Test
    fun pushSuppressionIsConsumedOnce() {
        // Keep this singleton-based test isolated if another test left a pending request.
        AppOpenHotStartSuppression.consumeNextHotStartSuppression()

        AppOpenHotStartSuppression.suppressNextHotStart()

        assertTrue(AppOpenHotStartSuppression.consumeNextHotStartSuppression())
        assertFalse(AppOpenHotStartSuppression.consumeNextHotStartSuppression())
    }

    @Test
    fun processResumeWithoutProcessStopDoesNotTriggerHotStart() {
        val gate = HotStartAppOpenGate()

        assertFalse(gate.consumeOnProcessResumed())
    }

    @Test
    fun eligibleProcessStopTriggersExactlyOneHotStart() {
        val gate = HotStartAppOpenGate()

        gate.onProcessStopped(eligible = true)

        assertTrue(gate.consumeOnProcessResumed())
        assertFalse(gate.consumeOnProcessResumed())
    }

    @Test
    fun suppressedProcessStopDoesNotTriggerHotStart() {
        val gate = HotStartAppOpenGate()

        gate.onProcessStopped(eligible = false)

        assertFalse(gate.consumeOnProcessResumed())
    }

    @Test
    fun uninstallLaunchWaitsForColdSplashAndHotStartResolution() {
        assertFalse(
            shouldOpenPendingUninstall(
                showSplash = true,
                pendingUninstallLaunch = true,
                hotStartPending = false,
                hotStartResolutionInFlight = false,
            )
        )
        assertFalse(
            shouldOpenPendingUninstall(
                showSplash = false,
                pendingUninstallLaunch = true,
                hotStartPending = true,
                hotStartResolutionInFlight = false,
            )
        )
        assertFalse(
            shouldOpenPendingUninstall(
                showSplash = false,
                pendingUninstallLaunch = true,
                hotStartPending = false,
                hotStartResolutionInFlight = true,
            )
        )
        assertTrue(
            shouldOpenPendingUninstall(
                showSplash = false,
                pendingUninstallLaunch = true,
                hotStartPending = false,
                hotStartResolutionInFlight = false,
            )
        )
    }
}
