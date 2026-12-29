package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeAdConfigTest {

    @Test
    fun `missing or invalid value defaults to interstitial`() {
        assertEquals(EpisodeAdType.INTERSTITIAL, EpisodeAdConfig.parse(""))
        assertEquals(EpisodeAdType.INTERSTITIAL, EpisodeAdConfig.parse("unknown"))
    }

    @Test
    fun `parses supported ad types ignoring case and whitespace`() {
        assertEquals(EpisodeAdType.REWARDED, EpisodeAdConfig.parse(" Rewarded "))
        assertEquals(EpisodeAdType.INTERSTITIAL, EpisodeAdConfig.parse(" INTERSTITIAL "))
    }
}
