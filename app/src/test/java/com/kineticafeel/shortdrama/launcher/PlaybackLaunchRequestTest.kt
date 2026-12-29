package com.kineticafeel.shortdrama.launcher

import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import org.junit.Assert.*
import org.junit.Test

class PlaybackLaunchRequestTest {
    @Test fun reminderEntryPreservesDramaEpisodeAndPlaySource() {
        val request = PlaybackLaunchRequest.fromExtras("story", 8, ReelPerksAnalytics.PlaySource.FLOATING_REMINDER)
        assertEquals(PlaybackLaunchRequest("story", 8, "floating_reminder"), request)
    }

    @Test fun oldUninstallIntentsKeepTheirOriginalAttribution() {
        listOf(null, "uninstall").forEach { source ->
            assertEquals(PlaybackLaunchRequest("story", 3, "uninstall"),
                PlaybackLaunchRequest.fromExtras("story", 3, source))
        }
    }

    @Test fun malformedExtrasCannotInjectAnAnalyticsSourceOrInvalidEpisode() {
        assertEquals(PlaybackLaunchRequest("story", 1, "uninstall"),
            PlaybackLaunchRequest.fromExtras("story", -1, "arbitrary_source"))
        assertNull(PlaybackLaunchRequest.fromExtras(null, 1, "floating_reminder"))
        assertNull(PlaybackLaunchRequest.fromExtras(" ", 1, "floating_reminder"))
    }
}
