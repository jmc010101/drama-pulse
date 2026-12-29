package com.kineticafeel.shortdrama.config

import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerAutoClaimPopupOnlineConfigTest {

    @Test
    fun `missing and invalid json keep current behavior disabled`() {
        assertEquals(
            PlayerAutoClaimPopupMode.DISABLED,
            PlayerAutoClaimPopupOnlineConfig.parse(null).mode,
        )
        assertEquals(
            PlayerAutoClaimPopupMode.DISABLED,
            PlayerAutoClaimPopupOnlineConfig.parse("").mode,
        )
        assertEquals(
            PlayerAutoClaimPopupMode.DISABLED,
            PlayerAutoClaimPopupOnlineConfig.parse("not-json").mode,
        )
    }

    @Test
    fun `all three named modes resolve`() {
        assertEquals(
            PlayerAutoClaimPopupMode.DISABLED,
            PlayerAutoClaimPopupOnlineConfig.resolveModes(
                noPopupEnabled = true,
                episodeIntervalEnabled = false,
                ringCompleteEnabled = false,
                rawEpisodeInterval = 2,
            ).mode,
        )
        assertEquals(
            PlayerAutoClaimPopupMode.EPISODE_INTERVAL,
            PlayerAutoClaimPopupOnlineConfig.resolveModes(
                noPopupEnabled = false,
                episodeIntervalEnabled = true,
                ringCompleteEnabled = false,
                rawEpisodeInterval = 2,
            ).mode,
        )
        assertEquals(
            PlayerAutoClaimPopupMode.RING_COMPLETE,
            PlayerAutoClaimPopupOnlineConfig.resolveModes(
                noPopupEnabled = false,
                episodeIntervalEnabled = false,
                ringCompleteEnabled = true,
                rawEpisodeInterval = 2,
            ).mode,
        )
    }

    @Test
    fun `zero or multiple enabled modes fall back to no popup`() {
        assertEquals(
            PlayerAutoClaimPopupConfig.DEFAULT,
            PlayerAutoClaimPopupOnlineConfig.resolveModes(false, false, false, 2),
        )
        assertEquals(
            PlayerAutoClaimPopupConfig.DEFAULT,
            PlayerAutoClaimPopupOnlineConfig.resolveModes(true, true, false, 2),
        )
        assertEquals(
            PlayerAutoClaimPopupConfig.DEFAULT,
            PlayerAutoClaimPopupOnlineConfig.resolveModes(true, true, true, 2),
        )
    }

    @Test
    fun `episode interval accepts one to one hundred and otherwise defaults to two`() {
        fun resolve(interval: Long) = PlayerAutoClaimPopupOnlineConfig.resolveModes(
            noPopupEnabled = false,
            episodeIntervalEnabled = true,
            ringCompleteEnabled = false,
            rawEpisodeInterval = interval,
        )

        assertEquals(1, resolve(1).episodeInterval)
        assertEquals(100, resolve(100).episodeInterval)
        assertEquals(2, resolve(0).episodeInterval)
        assertEquals(2, resolve(101).episodeInterval)
        assertEquals(2, resolve(Long.MAX_VALUE).episodeInterval)
    }

    @Test
    fun `external mode overrides online mode without replacing online fields`() {
        val online = PlayerAutoClaimPopupConfig(
            mode = PlayerAutoClaimPopupMode.EPISODE_INTERVAL,
            episodeInterval = 7,
        )

        assertEquals(
            PlayerAutoClaimPopupConfig(
                mode = PlayerAutoClaimPopupMode.RING_COMPLETE,
                episodeInterval = 7,
            ),
            PlayerAutoClaimPopupOnlineConfig.resolveEffectiveConfig(
                online = online,
                overrideMode = PlayerAutoClaimPopupMode.RING_COMPLETE,
            ),
        )
        assertEquals(
            online,
            PlayerAutoClaimPopupOnlineConfig.resolveEffectiveConfig(
                online = online,
                overrideMode = null,
            ),
        )
    }

    @Test
    fun `external mode override is persisted and can be cleared`() {
        val preferences = FakeSharedPreferences()
        val store = PlayerAutoClaimPopupOverrideStore(preferences)

        assertNull(store.read())
        store.write(PlayerAutoClaimPopupMode.RING_COMPLETE)
        assertEquals(
            PlayerAutoClaimPopupMode.RING_COMPLETE,
            PlayerAutoClaimPopupOverrideStore(preferences).read(),
        )

        store.write(null)
        assertNull(PlayerAutoClaimPopupOverrideStore(preferences).read())
    }
}
