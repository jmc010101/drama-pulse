package com.kineticafeel.shortdrama.ui.components

import com.remax.ads.AdFailure
import com.kineticafeel.shortdrama.ad.AdResult
import com.kineticafeel.shortdrama.ad.AdPositions
import kotlinx.coroutines.test.runTest
import net.corekit.metrics.data.AdDisplayAttempt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RewardAdsTest {
    @Test fun watchAdsAcceptsSdkSuccessWithoutAnImpressionEvent() = runTest {
        val attempt = AdDisplayAttempt(AdPositions.WATCH_ADS_EARN, "click")
        val shown = RewardAds.showInterstitial("watch", attempt.position, attempt) { AdResult.Success(Unit) }

        assertTrue(shown)
        assertNull(attempt.impressionSessionId)
    }

    @Test fun trackedAndOrdinaryInterstitialsUseTheSameSdkResult() = runTest {
        for (attempt in listOf(null, AdDisplayAttempt(AdPositions.WATCH_ADS_EARN, "click"))) {
            val position = attempt?.position ?: AdPositions.REWARD
            assertFalse(RewardAds.showInterstitial("skipped", position, attempt) { null })
            assertFalse(RewardAds.showInterstitial("no-fill", position, attempt) {
                AdResult.Failure(AdFailure.NoInventory())
            })
            assertTrue(RewardAds.showInterstitial("retry", position, attempt) { AdResult.Success(Unit) })
        }
    }
}
