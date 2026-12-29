package com.kineticafeel.shortdrama.ui.components

import com.android.common.bill.ads.AdException
import com.android.common.bill.ads.AdResult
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
                AdResult.Failure(AdException(1002, "No fill"))
            })
            assertTrue(RewardAds.showInterstitial("retry", position, attempt) { AdResult.Success(Unit) })
        }
    }
}
