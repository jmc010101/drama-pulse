package com.kineticafeel.shortdrama.pushintegration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushEligibilityTest {
    @Test
    fun specialMarketCheckInCopyUsesSpecialVariantWhenEitherConditionMatches() {
        assertEquals("br_high_balance", resolveSpecialCheckInCopyVariant(oldEnough = true, highBalance = false))
        assertEquals("br_high_balance", resolveSpecialCheckInCopyVariant(oldEnough = false, highBalance = true))
        assertEquals("br_high_balance", resolveSpecialCheckInCopyVariant(oldEnough = true, highBalance = true))
        assertEquals("default", resolveSpecialCheckInCopyVariant(oldEnough = false, highBalance = false))
    }

    @Test
    fun firstRetentionCheckAfter48HoursDoesNotBackfill24Hours() {
        assertEquals("inactive_48h", resolveRetentionStage(60, 24, 48)?.variant)
        assertEquals("inactive_24h", resolveRetentionStage(30, 24, 48)?.variant)
        assertNull(resolveRetentionStage(23, 24, 48))
    }
}
