package com.kineticafeel.shortdrama.data

import org.junit.Assert.*
import org.junit.Test

class DramaFeedRefreshTest {
    private fun drama(id: String) = Drama(id, id, 1, "cover", "description")

    @Test fun refreshPreservesCurrentPlaybackIndexAndReplacesUpcomingVideos() {
        val result = refreshForYouDramas(listOf(drama("watched"), drama("playing"), drama("old-next")),
            "playing", listOf(drama("new-next"), drama("new-after")))
        assertEquals(listOf("watched", "playing", "new-next", "new-after"), result.map { it.id })
    }

    @Test fun latestMetadataWinsWithoutRepeatingAlreadyVisibleVideos() {
        val updated = drama("playing").copy(title = "new title")
        val result = refreshForYouDramas(listOf(drama("playing")), "playing", listOf(drama("new"), updated, drama("new")))
        assertEquals(listOf("playing", "new"), result.map { it.id })
        assertEquals("new title", result.first().title)
    }

    @Test fun emptySuccessfulRefreshClearsOldFeedAndNoPreviewUsesFreshOrder() {
        assertTrue(refreshForYouDramas(listOf(drama("old")), "old", emptyList()).isEmpty())
        assertEquals(listOf(drama("new")), refreshForYouDramas(emptyList(), null, listOf(drama("new"))))
    }
}
