package com.kineticafeel.shortdrama.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRewardSamplerTest {
    @Test fun repeatedPositionDuringContinuousPlaybackDoesNotCostWatchTime() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 0, 1f, true)
        val first = requireNotNull(sampler.sample(1_000, 1_000, 1f, true))
        assertNull(sampler.sample(1_010, 1_000, 1f, true))
        val next = requireNotNull(sampler.sample(2_000, 2_000, 1f, true))
        val end = sampler.finish(30_000, 30_000, 1f)
        assertEquals(30_000L, first.elapsed + next.elapsed + requireNotNull(end.sample).elapsed)
    }

    @Test fun finalPositionInTheSameMillisecondSettlesOnlyUncreditedTime() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 0, 1f, true)
        val first = requireNotNull(sampler.sample(30_000, 29_999, 1f, true))
        val end = sampler.finish(30_000, 30_000, 1f)
        assertEquals(30_000L, end.naturalEndPositionMillis)
        assertEquals(30_000L, first.elapsed + requireNotNull(end.sample).elapsed)
        assertEquals(PlaybackSample(29_999, 30_000, 1), end.sample)
        assertNull(sampler.finish(30_000, 30_000, 1f).naturalEndPositionMillis)
    }

    @Test fun sameMillisecondAfterSeekCannotProduceAFakeEnd() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 0, 1f, true)
        sampler.seek(1_000, 1_000, 29_999, 1f, true)
        val end = sampler.finish(1_000, 30_000, 1f)
        assertNull(end.sample)
        assertNull(end.naturalEndPositionMillis)
    }

    @Test fun positionJitterDoesNotLoseTimeAcrossAContinuousThirtySecondPlay() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 0, 1f, true)
        var played = 0L
        for (second in 1L..29L) {
            val position = second * 1000 - (second % 2) * 10
            played += requireNotNull(sampler.sample(second * 1000, position, 1f, true)).elapsed
        }
        played += requireNotNull(sampler.finish(30_000, 30_000, 1f).sample).elapsed
        assertEquals(30_000L, played)
    }

    @Test fun timingCorrectionDoesNotCrossASeekOrPause() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 0, 1f, true)
        sampler.seek(1_000, 980, 20_000, 1f, true)
        assertEquals(1_000L, sampler.sample(2_000, 21_020, 1f, false)?.elapsed)
        sampler.sample(9_000, 21_020, 1f, true)
        assertEquals(500L, sampler.finish(20_000, 21_520, 1f).sample?.elapsed)
    }

    @Test
    fun naturalEndCreditsTheRemainderBeforeTheNextTick() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(10_000, 0, 1f, playing = true)
        assertEquals(PlaybackSample(0, 1_000, 1_000), sampler.sample(11_000, 1_000, 1f, playing = true))
        assertEquals(PlaybackSample(1_000, 1_315, 315), sampler.sample(11_315, 1_315, 1f, playing = false))
        assertNull(sampler.sample(11_500, 1_315, 1f, playing = false))
    }

    @Test
    fun pausedTimeIsExcludedEvenWhenPlaybackResumesAtTheSamePosition() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 0, 1f, playing = true)
        assertEquals(PlaybackSample(0, 200, 200), sampler.sample(200, 200, 1f, playing = false))
        assertNull(sampler.sample(8_000, 200, 1f, playing = true))
        assertEquals(PlaybackSample(200, 400, 200), sampler.sample(8_200, 400, 1f, playing = true))
    }

    @Test
    fun seekingSettlesActualPlaybackBeforeReplacingThePositionBaseline() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(1000, 200, 1f, playing = true)
        assertEquals(PlaybackSample(200, 700, 500),
            sampler.seek(1500, 700, 70_000, 1f, playing = true))
        assertEquals(PlaybackSample(70_000, 70_300, 300),
            sampler.sample(1800, 70_300, 1f, playing = true))
    }

    @Test
    fun resetAtDiscontinuityNeverCreditsTheSeekDistance() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(100, 200, 1f, playing = true)
        sampler.reset()
        assertNull(sampler.sample(300, 12_000, 1f, playing = true))
        assertEquals(PlaybackSample(12_000, 12_600, 300), sampler.sample(600, 12_600, 2f, playing = true))
    }

    @Test fun seekingToTheEndDoesNotProduceANaturalEnd() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 0, 1f, playing = true)
        assertEquals(PlaybackSample(0, 1_000, 1_000), sampler.seek(1_000, 1_000, 60_000, 1f, playing = false))
        assertNull(sampler.finish(1_000, 60_000, 1f).naturalEndPositionMillis)
    }

    @Test fun playingTheTailAfterSeekingCanNaturallyEndAndSettlesOnlyTheTail() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 0, 1f, playing = true)
        sampler.seek(1_000, 1_000, 59_000, 1f, playing = true)
        val end = sampler.finish(2_000, 60_000, 1f)

        assertEquals(PlaybackSample(59_000, 60_000, 1_000), end.sample)
        assertEquals(60_000L, end.naturalEndPositionMillis)
        val duplicate = sampler.finish(2_000, 60_000, 1f)
        assertTrue(duplicate.sample == null && duplicate.naturalEndPositionMillis == null)
    }

    @Test fun delayedEndCallbackDoesNotTreatTheWaitAfterPlaybackAsWatchTime() {
        val sampler = PlaybackRewardSampler()
        sampler.sample(0, 59_000, 1f, playing = true)

        val end = sampler.finish(31_000, 60_000, 1f)

        assertEquals(PlaybackSample(59_000, 60_000, 1_000), end.sample)
        assertEquals(60_000L, end.naturalEndPositionMillis)
    }
}
