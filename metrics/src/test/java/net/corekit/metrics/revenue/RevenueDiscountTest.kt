package net.corekit.metrics.revenue

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevenueDiscountTest {
    @Test
    fun validRatesScaleTheOriginalAmount() = runBlocking {
        val originalAmount = 0.125

        assertEquals(0.0, scaleRevenue(originalAmount, "rev_rate_adj") { "0" })
        assertEquals(0.0625, scaleRevenue(originalAmount, "rev_rate_adj") { " 0.5 " })
        assertEquals(originalAmount, scaleRevenue(originalAmount, "rev_rate_adj") { "1" })
    }

    @Test
    fun invalidOrMissingRatesSkipTheAdditionalReport() = runBlocking {
        val invalidRates = listOf(null, "", "   ", "invalid", "-0.01", "1.01", "NaN", "Infinity", "-Infinity")

        for (rate in invalidRates) {
            assertNull("Expected to skip rate $rate", scaleRevenue(0.125, "rev_rate_adj") { rate })
        }
    }

    @Test
    fun firebaseUsesLegacyRateOnlyWhenPrimaryIsMissingOrBlank() = runBlocking {
        for (primaryRate in listOf(null, "", " \t ")) {
            val requestedKeys = mutableListOf<String>()
            val amount = scaleRevenue(0.125, "rev_rate_fire", "rev_rate_fir") { key ->
                requestedKeys += key
                if (key == "rev_rate_fire") primaryRate else "0.5"
            }

            assertEquals(0.0625, amount)
            assertEquals(listOf("rev_rate_fire", "rev_rate_fir"), requestedKeys)
        }
    }

    @Test
    fun firebaseNeverFallsBackWhenPrimaryIsNonBlank() = runBlocking {
        val cases = listOf("0" to 0.0, "1" to 0.125, "invalid" to null, "1.01" to null)

        for ((primaryRate, expected) in cases) {
            val amount = scaleRevenue(0.125, "rev_rate_fire", "rev_rate_fir") { key ->
                assertEquals("rev_rate_fire", key)
                primaryRate
            }

            assertEquals(expected, amount)
        }
    }
}
