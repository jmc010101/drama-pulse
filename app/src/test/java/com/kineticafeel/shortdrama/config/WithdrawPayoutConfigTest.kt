package com.kineticafeel.shortdrama.config

import com.kineticafeel.shortdrama.i18n.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class WithdrawPayoutConfigTest {

    @Test
    fun onlineConfigCannotOverridePaymentServiceTierIds() {
        val config = WithdrawConfigLoader.parseOrNull(
            json =
                """
                {
                  "tiers": [
                    {
                      "id": "tier_01",
                      "amount": { "us": 0.1, "br": 0.5 },
                      "threshold": { "watch": 8 },
                      "payout": {
                        "dailyApiLimitsByAge": [{ "day": 1, "maxCount": 5 }],
                        "br": { "itemId": 999, "amount": { "prod": "999" } }
                      }
                    },
                    {
                      "id": "tier_02",
                      "amount": { "us": 0.3, "br": 1.5 },
                      "threshold": { "watch": 18 },
                      "payout": {}
                    }
                  ]
                }
                """.trimIndent(),
            appLanguage = AppLanguage.PORTUGUESE_BR,
        )

        assertNotNull(config)
        val payouts = config!!.tiers.map { requireNotNull(it.payout) }
        assertEquals(listOf(0, 1), payouts.map { it.serviceTierIndex })
        assertEquals(5, payouts.first().effectiveDailyApiLimit(userAgeDay = 1))
    }
}
