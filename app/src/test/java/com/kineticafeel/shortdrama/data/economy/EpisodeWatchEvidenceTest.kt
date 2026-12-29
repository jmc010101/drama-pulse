package com.kineticafeel.shortdrama.data.economy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeWatchEvidenceTest {
    @Test fun inconsistentPositiveDurationDefersBothDecisionsUntilCorrected() {
        val evidence = EpisodeWatchEvidence().record(PlaybackSlice(0, 40_000, 40_000))
        assertFalse(evidence.evaluate(32_000).effectiveWatch)
        val ended = evidence.reachNaturalEnd(40_000)
        assertFalse(ended.evaluate(20_000).contentComplete)
        assertFalse(ended.evaluate(60_000).effectiveWatch)
        assertTrue(ended.evaluate(40_000).contentComplete)
        assertTrue(ended.evaluate(40_000).effectiveWatch)
    }

    @Test fun longEpisodeQualifiesAtThirtySecondsWithoutCompleting() {
        val evidence = EpisodeWatchEvidence().record(PlaybackSlice(0, 30_000, 30_000))
        val result = evidence.evaluate(60_000)

        assertTrue(result.effectiveWatch)
        assertFalse(result.contentComplete)
        assertEquals(30_000L, result.coveredMillis)
    }

    @Test fun shortEpisodeNeedsNinetyFivePercentAndNaturalEnd() {
        val evidence = EpisodeWatchEvidence().record(PlaybackSlice(1_000, 20_000, 19_000))
        assertFalse(evidence.evaluate(20_000).effectiveWatch)
        val result = evidence.reachNaturalEnd(20_000).evaluate(20_000)

        assertTrue(result.effectiveWatch)
        assertTrue(result.contentComplete)
        assertEquals(19_000L, result.coveredMillis)
    }

    @Test fun playbackOverlapCountsAsTimeButCannotFillSkippedCoverage() {
        val evidence = EpisodeWatchEvidence()
            .record(PlaybackSlice(0, 15_000, 15_000))
            .record(PlaybackSlice(0, 15_000, 15_000))
            .record(PlaybackSlice(19_000, 20_000, 1_000))
            .reachNaturalEnd(20_000)
        val result = evidence.evaluate(20_000)

        assertEquals(31_000L, evidence.elapsedMillis)
        assertEquals(16_000L, result.coveredMillis)
        assertFalse(result.effectiveWatch)
        assertFalse(result.contentComplete)
    }

    @Test fun contentCanCompleteAtDoubleSpeedBeforeThirtySecondsOfRealTime() {
        val evidence = EpisodeWatchEvidence().record(PlaybackSlice(0, 40_000, 20_000))
        val result = evidence.reachNaturalEnd(40_000).evaluate(40_000)

        assertFalse(result.effectiveWatch)
        assertTrue(result.contentComplete)
    }

    @Test fun fillingSkippedCoverageAfterAnUnqualifiedEndStillNeedsANewNaturalEnd() {
        val endedWithGap = EpisodeWatchEvidence().record(PlaybackSlice(10_000, 20_000, 10_000)).reachNaturalEnd(20_000)
        val filledGap = endedWithGap.record(PlaybackSlice(0, 10_000, 10_000))

        assertFalse(filledGap.evaluate(20_000).contentComplete)
        assertTrue(filledGap.reachNaturalEnd(20_000).evaluate(20_000).contentComplete)
    }

    @Test fun unknownDurationDefersBothDecisionsAndKeepsObservedEvidence() {
        val evidence = EpisodeWatchEvidence().record(PlaybackSlice(0, 40_000, 40_000)).reachNaturalEnd(40_000)
        assertFalse(evidence.evaluate(0).effectiveWatch)
        assertFalse(evidence.evaluate(Long.MIN_VALUE + 1).contentComplete)
        assertTrue(evidence.evaluate(40_000).effectiveWatch)
        assertTrue(evidence.evaluate(40_000).contentComplete)
    }

    @Test fun repeatedSamplesBeforeDurationIsAvailableKeepOnlyAnIndependentEnd() {
        val replay = EpisodePlaybackObservation(PlaybackSlice(0, 1_000, 1_000), 0, 25_000)
        val complete = EpisodeWatchEvidence().record(PlaybackSlice(0, 20_000, 20_000)).reachNaturalEnd(20_000)
        val pending = complete.withObservation(replay)
            .withObservation(replay.copy(slice = PlaybackSlice(1_000, 2_000, 1_000), durationMillis = 10_000))
        assertFalse(pending.evaluate(10_000).contentComplete)
        assertTrue(pending.evaluate(20_000).contentComplete)
        assertEquals(22_000L, pending.elapsedMillis)

        val atThreshold = EpisodeWatchEvidence().record(PlaybackSlice(1_000, 20_000, 19_000)).reachNaturalEnd(20_000)
        assertTrue(atThreshold.withObservation(replay).evaluate(20_000).contentComplete)
        val incomplete = EpisodeWatchEvidence().record(PlaybackSlice(2_000, 20_000, 18_000)).reachNaturalEnd(20_000)
        assertFalse(incomplete.withObservation(replay).evaluate(20_000).contentComplete)
    }

    @Test fun scopeBoundarySplitsMediaCoverageInProportionToPlaybackTime() {
        val sample = PlaybackSlice(100, 500, 200)
        assertEquals(PlaybackSlice(100, 300, 100), sample.subSlice(0, 100))
        assertEquals(PlaybackSlice(300, 500, 100), sample.subSlice(100, 200))
    }
}
