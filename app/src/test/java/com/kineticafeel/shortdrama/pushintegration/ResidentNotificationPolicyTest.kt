package com.kineticafeel.shortdrama.pushintegration

import com.kineticafeel.shortdrama.HotStartAppOpenGate
import com.kineticafeel.shortdrama.config.ResidentNotificationMode
import org.junit.Assert.*
import org.junit.Test

class ResidentNotificationPolicyTest {
    @Test fun completedPlaybackReturnsToNextEpisodeWhilePauseStaysInBackground() {
        assertNull(residentPlaybackReturnAction(ended = false, episode = 2, totalEpisodes = 8))
        val action = residentPlaybackReturnAction(ended = true, episode = 2, totalEpisodes = 8)
        assertEquals(ResidentAction.NEXT, action)
        assertEquals(3, residentEpisodeTarget(ResidentOpenRequest("ended", action!!, "drama", 2), 8))
        assertEquals(ResidentAction.OPEN, residentPlaybackReturnAction(ended = true, episode = 8, totalEpisodes = 8))
        assertEquals(ResidentAction.OPEN, residentPlaybackReturnAction(ended = true, episode = 1, totalEpisodes = 1))
    }

    @Test fun bRequiresBothPaidAttributionAndMoneyFeature() {
        for (mode in ResidentNotificationMode.entries) for (paid in listOf(false, true)) for (money in listOf(false, true)) {
            assertEquals(mode == ResidentNotificationMode.B && paid && money, canShowResidentProgress(mode, paid, money))
        }
    }

    @Test fun notificationSwitchUsesSourceEpisodeAndClampsAtPlayableBoundaries() {
        fun target(action: ResidentAction, episode: Int, count: Int = 8) =
            residentEpisodeTarget(ResidentOpenRequest("test", action, "drama", episode), count)
        assertEquals(3, target(ResidentAction.PREVIOUS, 4))
        assertEquals(5, target(ResidentAction.NEXT, 4))
        assertEquals(4, target(ResidentAction.OPEN, 4))
        assertEquals(1, target(ResidentAction.PREVIOUS, 1))
        assertEquals(8, target(ResidentAction.NEXT, 8))
        assertEquals(1, target(ResidentAction.NEXT, 1, 0))
        assertEquals(8, target(ResidentAction.NEXT, Int.MAX_VALUE))
    }

    @Test fun playbackReturnSkipsExactlyOneHotStartEvenWhenReturningViaLauncher() {
        ResidentNotificationRouting.consumeReturnSuppression()
        val gate = HotStartAppOpenGate()
        gate.onProcessStopped(true)
        ResidentNotificationRouting.onBackgroundPlayback()
        assertFalse(gate.consumeOnProcessResumed(ResidentNotificationRouting.consumeReturnSuppression()))
        assertFalse(gate.pending)
        gate.onProcessStopped(true)
        assertTrue(gate.consumeOnProcessResumed(ResidentNotificationRouting.consumeReturnSuppression()))
    }

    @Test fun ineligibleTransitionDoesNotLeakSuppressionIntoNextReturn() {
        ResidentNotificationRouting.consumeReturnSuppression()
        val gate = HotStartAppOpenGate()
        gate.onProcessStopped(false)
        ResidentNotificationRouting.onBackgroundPlayback()
        assertFalse(gate.consumeOnProcessResumed(ResidentNotificationRouting.consumeReturnSuppression()))
        gate.onProcessStopped(true)
        assertTrue(gate.consumeOnProcessResumed(ResidentNotificationRouting.consumeReturnSuppression()))
    }
    @Test fun quickReturnDoesNotSuppressALaterUnrelatedBackgroundSession() {
        ResidentNotificationRouting.onBackgroundPlayback()
        ResidentNotificationRouting.onForegroundPlayback()
        // No process stop/resume happened during that brief trip.
        ResidentNotificationRouting.onProcessStopped()
        assertFalse(ResidentNotificationRouting.consumeReturnSuppression())
    }
}
