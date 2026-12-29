package com.kineticafeel.shortdrama.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodePlaybackProgressTest {
    @Test
    fun fractionUsesSavedPositionWithinTheEpisode() {
        assertEquals(0.25f, EpisodePlaybackProgress(30_000, 120_000).fraction, 0f)
    }

    @Test
    fun missingOrUnknownDurationShowsEmptyProgress() {
        assertEquals(0f, EpisodePlaybackProgress().fraction, 0f)
        assertEquals(0f, EpisodePlaybackProgress(30_000, 0).fraction, 0f)
        assertEquals(0f, EpisodePlaybackProgress(30_000, -1).fraction, 0f)
    }

    @Test
    fun invalidPositionsAreClampedToTheTrack() {
        assertEquals(0f, EpisodePlaybackProgress(-1, 120_000).fraction, 0f)
        assertEquals(1f, EpisodePlaybackProgress(130_000, 120_000).fraction, 0f)
    }
}
