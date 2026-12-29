package com.kineticafeel.shortdrama.ui.screens.tasks

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class CashPoolCountdownTest {
    @Test fun showsDaysOnlyAbove24Hours() {
        assertEquals(CashPoolCountdown(0, "23:59:59"), cashPoolCountdown(86_399_000, Locale.US))
        assertEquals(CashPoolCountdown(0, "24:00:00"), cashPoolCountdown(86_400_000, Locale.US))
        assertEquals(CashPoolCountdown(1, "00:00:01"), cashPoolCountdown(86_400_001, Locale.US))
    }

    @Test fun showsWholeDaysWithTheRemainingTime() {
        assertEquals(CashPoolCountdown(3, "23:56:28"), cashPoolCountdown(345_388_000, Locale.US))
    }

    @Test fun roundsUpToTheNextSecondUntilTheCountdownReachesZero() {
        assertEquals(CashPoolCountdown(0, "00:00:01"), cashPoolCountdown(1, Locale.US))
        assertEquals(CashPoolCountdown(0, "00:00:00"), cashPoolCountdown(0, Locale.US))
        assertEquals(CashPoolCountdown(0, "00:00:00"), cashPoolCountdown(-1_000, Locale.US))
    }

    @Test fun timeUsesTheSelectedLocalesDigits() {
        val locale = Locale.forLanguageTag("ar-EG-u-nu-arab")
        assertEquals(CashPoolCountdown(1, "٠٠:٠٠:٠١"), cashPoolCountdown(86_401_000, locale))
    }
}
