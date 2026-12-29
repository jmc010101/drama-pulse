package com.kineticafeel.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushBadgeControllerTest {
    @Test
    fun `ineligible user does not receive a managed badge`() {
        assertNull(resolveFcmBadgeNumber(eligible = false) { 42 })
    }

    @Test
    fun `eligible user receives generated number`() {
        assertEquals(12, resolveFcmBadgeNumber(eligible = true) { 12 })
    }

    @Test
    fun `generated number is constrained to product range`() {
        assertEquals(1, resolveFcmBadgeNumber(eligible = true) { -1 })
        assertEquals(16, resolveFcmBadgeNumber(eligible = true) { 100 })
    }

    @Test
    fun `all supported notification slots cannot exceed total badge limit`() {
        val maximumPerSlot = resolveFcmBadgeNumber(eligible = true) { Int.MAX_VALUE }!!

        assertEquals(96, maximumPerSlot * PushTypeIds.supported.size)
    }
}
