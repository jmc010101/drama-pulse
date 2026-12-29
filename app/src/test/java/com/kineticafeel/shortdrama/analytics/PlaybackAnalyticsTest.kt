package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.data.economy.EconomyDao
import com.kineticafeel.shortdrama.data.economy.FakeEconomyDao
import com.kineticafeel.shortdrama.data.economy.PlaybackReportEntity
import com.kineticafeel.shortdrama.data.economy.deliverPlaybackAnalytics
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.corekit.core.report.ReportDataManager
import net.corekit.core.report.ReporterData
import net.corekit.metrics.data.PlaybackEventProperties
import net.corekit.metrics.data.ThinkingReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlaybackAnalyticsTest {
    @Test fun failedStatusAndCleanupWritesDoNotResendAcceptedEvents() = runTest {
        val store = FakeEconomyDao()
        val dao = object : EconomyDao by store {
            var statusAttempts = 0
            var cleanupAttempts = 0
            override suspend fun updatePlaybackAnalytics(id: String, thinkingPending: Boolean, firebasePending: Boolean) {
                if (++statusAttempts == 1) error("status update failed")
                store.updatePlaybackAnalytics(id, thinkingPending, firebasePending)
            }
            override suspend fun deleteHandledPlaybackReport(id: String) {
                if (++cleanupAttempts == 1) error("cleanup failed")
                store.deleteHandledPlaybackReport(id)
            }
        }
        store.insertPlaybackReport(report().copy(payoutPending = false))
        val thinking = RecordingReporter("ThinkingData")
        val firebase = RecordingReporter("Firebase")
        ReportDataManager.setReporters(listOf(thinking, firebase))
        try {
            backgroundScope.launch { deliverPlaybackAnalytics(dao) { "install-1" } }
            advanceTimeBy(5_001)
            assertEquals(2, dao.statusAttempts)
            assertFalse(store.playbackReports.single().let { it.thinkingPending || it.firebasePending })
            advanceTimeBy(5_000)
            assertEquals(2, dao.cleanupAttempts)
            assertTrue(store.playbackReports.isEmpty())
            assertEquals(1, firebase.events.size)
            assertEquals(1, thinking.events.size)
        } finally {
            ReportDataManager.setReporters(emptyList())
        }
    }

    @Test fun registeringAnUninitializedThinkingReporterDoesNotFinishDelivery() = runTest {
        val dao = FakeEconomyDao()
        dao.insertPlaybackReport(report())
        dao.insertPlaybackReport(report().copy(id = "watch", eventName = "video_effective_watch_qualified", payoutPending = false))
        val firebase = RecordingReporter("Firebase")
        ReportDataManager.setReporters(listOf(ThinkingReporter(), firebase))
        try {
            backgroundScope.launch { deliverPlaybackAnalytics(dao) { "install-1" } }
            advanceTimeBy(1)
            assertEquals(2, firebase.events.size)
            assertTrue(dao.playbackReports.all { it.thinkingPending && !it.firebasePending })
            val thinking = RecordingReporter("ThinkingData")
            ReportDataManager.setReporters(listOf(thinking, firebase))
            advanceTimeBy(5_001)
            assertEquals(2, thinking.events.size)
            assertEquals(2, firebase.events.size)
            val remaining = dao.playbackReports.single()
            assertTrue(remaining.payoutPending)
            assertFalse(remaining.thinkingPending || remaining.firebasePending)
        } finally {
            ReportDataManager.setReporters(emptyList())
        }
    }

    @Test fun onlyFirebaseIsRetriedWhenThinkingAlreadyAccepted() {
        val thinking = RecordingReporter("ThinkingData")
        val firebase = RecordingReporter("Firebase")
        ReportDataManager.setReporters(listOf(thinking))
        try {
            val pending = ReelPerksAnalytics.reportPlayback(report(), "install-1")
            assertTrue(pending.firebasePending && !pending.thinkingPending)
            ReportDataManager.setReporters(listOf(thinking, firebase))
            val handled = ReelPerksAnalytics.reportPlayback(pending, "install-1")
            assertFalse(handled.thinkingPending || handled.firebasePending)
            assertEquals(1, thinking.events.size)
            assertEquals(1, firebase.events.size)
        } finally {
            ReportDataManager.setReporters(emptyList())
        }
    }

    @Test fun completionPayloadUsesMillisecondsAndRatioBetweenZeroAndOne() {
        val report = report()

        assertEquals(mapOf(
            "drama_id" to "drama", "episode_index" to 2, "episode_duration_ms" to 20_000L,
            "watch_duration_ms" to 19_500L, "coverage_duration_ms" to 19_000L,
            "coverage_ratio" to 0.95, "natural_end" to true, "rule_version" to 1,
        ), playbackAnalyticsProperties(report))
    }

    @Test fun reportDedupeIsStableAcrossRetriesAndScopedToAnInstallationAndEvent() {
        val report = report()
        assertEquals(playbackAnalyticsDeduplicationId("install-1", report.id), playbackAnalyticsDeduplicationId("install-1", report.id))
        assertNotEquals(playbackAnalyticsDeduplicationId("install-1", report.id), playbackAnalyticsDeduplicationId("install-2", report.id))
        assertNotEquals(playbackAnalyticsDeduplicationId("install-1", report.id),
            playbackAnalyticsDeduplicationId("install-1", "video_effective_watch_qualified:drama:2"))
    }

    @Test fun bothPlaybackEventsReachBothRegisteredReportersWithTheSameFields() {
        val thinking = RecordingReporter("ThinkingData")
        val firebase = RecordingReporter("Firebase")
        val completed = report()
        val qualified = completed.copy(
            id = "video_effective_watch_qualified:drama:2",
            eventName = "video_effective_watch_qualified",
            episodeDurationMillis = 60_000,
            watchDurationMillis = 30_000,
            coverageDurationMillis = 30_000,
            naturalEnd = false,
            payoutPending = false,
        )

        ReportDataManager.setReporters(listOf(thinking, firebase))
        try {
            for (report in listOf(qualified, completed)) {
                val handled = ReelPerksAnalytics.reportPlayback(report, "install-1")
                assertFalse(handled.thinkingPending || handled.firebasePending)
            }
        } finally {
            ReportDataManager.setReporters(emptyList())
        }

        assertEquals(listOf("video_effective_watch_qualified", "video_play_complete"), firebase.events.map { it.first })
        assertEquals(thinking.events, firebase.events)
        assertEquals(listOf(30_000L, 19_500L), firebase.events.map { it.second["watch_duration_ms"] })
        assertEquals(listOf(0.5, 0.95), firebase.events.map { it.second["coverage_ratio"] })
        assertEquals(listOf(false, true), firebase.events.map { it.second["natural_end"] })
        assertEquals(listOf("us", "us"), firebase.events.map { it.second["app_market"] })
        assertEquals(listOf("en", "en"), firebase.events.map { it.second["app_language"] })
    }

    @Test fun playbackIsStillPendingWhenReportersHaveNotBeenRegistered() {
        ReportDataManager.setReporters(emptyList())
        assertEquals(report(), ReelPerksAnalytics.reportPlayback(report(), "install-1"))
    }

    private class RecordingReporter(private val name: String) : ReporterData {
        val events = mutableListOf<Pair<String, Map<String, Any>>>()

        override fun getName() = name
        override fun reportData(eventName: String, data: Map<String, Any>) {
            events += eventName to data.toMap()
            val event = data as PlaybackEventProperties
            if (name == "ThinkingData") event.thinkingAccepted = true else event.firebaseAccepted = true
        }
        override fun setCommonParams(params: Map<String, Any>) = Unit
        override fun setUserParams(params: Map<String, Any>) = Unit
    }

    private fun report() = PlaybackReportEntity("video_play_complete:drama:2", "video_play_complete", "drama", 2,
        20_000, 19_500, 19_000, true, 1, 52_000, "us", "en", payoutPending = true)
}
