package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.data.economy.FakeEconomyDao
import com.kineticafeel.shortdrama.data.economy.PlaybackReportEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PayoutEventReporterTest {

    private data class SentEvent(
        val type: PayoutEventType,
        val value: Double,
        val adType: String?,
    )

    @Test
    fun adEvents_useDocumentedTypesAndValues() {
        val sent = mutableListOf<SentEvent>()
        val reporter = PayoutEventReporter(
            enqueueEvent = { type, value, adType, _ -> sent += SentEvent(type, value, adType) },
        )

        reporter.reportAdComplete(value = 0.012, adType = "rewarded")

        assertEquals(listOf(SentEvent(PayoutEventType.AD_COMPLETE, 0.012, "rewarded")), sent)
    }

    @Test
    fun onlyCompletionReachesPayoutAndTheAnalyticsCopySurvives() = runTest {
        val dao = FakeEconomyDao()
        val watch = PlaybackReportEntity("watch", "video_effective_watch_qualified", "drama", 1,
            60_000, 30_000, 30_000, false, 1, 50_000, "us", "en")
        val complete = watch.copy(id = "complete", eventName = "video_play_complete", payoutPending = true)
        dao.insertPlaybackReport(watch)
        dao.insertPlaybackReport(complete)
        val queue = PlaybackPayoutQueue(dao)
        val event = requireNotNull(queue.first())

        assertEquals(PendingPayoutEvent(PayoutEventType.CONTENT_COMPLETE, 0.0, null, "complete", languageTag = "en", marketKey = "us"), event)
        queue.update(event.copy(retryCount = 1, nextAttemptAtMillis = 60_000, inFlight = true))
        assertEquals(event.copy(retryCount = 1, nextAttemptAtMillis = 60_000, inFlight = true), PlaybackPayoutQueue(dao).first())
        queue.remove(event.id)
        assertNull(queue.first())
        assertEquals(listOf("watch", "complete"), dao.playbackReports.map { it.id })
        assertTrue(dao.playbackReports.all { it.thinkingPending && it.firebasePending })
    }

    @Test
    fun invalidAdValues_areDroppedBeforeNetwork() {
        val sent = mutableListOf<Double>()
        val reporter = PayoutEventReporter(
            enqueueEvent = { _, value, _, _ -> sent += value },
        )

        reporter.reportAdComplete(Double.NaN, "banner")
        reporter.reportAdComplete(Double.POSITIVE_INFINITY, "interstitial")
        reporter.reportAdComplete(-0.01, "rewarded")

        assertEquals(emptyList<Double>(), sent)
    }

}
