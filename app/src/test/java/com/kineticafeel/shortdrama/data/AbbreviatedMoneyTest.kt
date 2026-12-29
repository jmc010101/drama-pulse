package com.kineticafeel.shortdrama.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AbbreviatedMoneyTest {
    @Test fun indonesianCheckInRewards() {
        assertEquals("Rp140K", abbreviatedMoney(140453.0, "IDR", "id-ID"))
        assertEquals("Rp1,8M", abbreviatedMoney(1755668.0, "IDR", "id-ID"))
        assertEquals("Rp878K", abbreviatedMoney(877834.0, "IDR", "id-ID"))
    }

    @Test fun boundariesAndSmallAmounts() {
        assertNull(abbreviatedMoney(999.0, "USD", "en-US"))
        assertEquals("$1K", abbreviatedMoney(1000.0, "USD", "en-US"))
        assertEquals("$1M", abbreviatedMoney(999500.0, "USD", "en-US"))
        assertEquals("$1B", abbreviatedMoney(999500000.0, "USD", "en-US"))
    }
}
