package com.kineticafeel.shortdrama.mmup

import net.corekit.core.ads.RevenueAdData
import net.corekit.core.ads.RevenueInfo
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MmupAdReporterTest {
    private fun data(format: String = "Rewarded", value: Double = 0.012345) = RevenueAdData(
        revenue = RevenueInfo(value, "USD"),
        adRevenueNetwork = "AdMob",
        adRevenueUnit = "unit-123",
        adRevenuePlacement = "player",
        adFormat = format,
        platform = "TopOn",
        adSourceId = "source-456",
    )

    @Test fun `disabled malformed and incomplete configs disable sdk`() {
        for (raw in listOf("", "invalid", "{}", "{\"enable\":\"0\"}", "{\"enable\":\"1\"}")) {
            assertNull(MmupConfig.parse(raw))
        }
        val config = MmupConfig.parse("""{"enable":"1","app_id":"app","edge_url":"edge","event_url":"event"}""")
        assertEquals(MmupConfig("app", "edge", "event"), config)
    }

    @Test fun `payload keeps callback values and sends attribution as json string`() {
        val json = data().toMmupCallbackJson(mapOf("network" to "network", "campaign" to "完整活动名", "adgroup" to "group", "creative" to "video"))
        assertEquals(0.012345, json.getDouble("revenue"), 0.0)
        assertEquals("USD", json.getString("currency"))
        assertEquals("Rewarded", json.getString("adType"))
        assertEquals("TopOn", json.getString("platform"))
        assertEquals("unit-123", json.getString("adUnitId"))
        assertEquals("AdMob", json.getString("adSource"))
        assertEquals("source-456", json.getString("adSourceId"))
        assertTrue(json.get("extra_info") is String)
        val extra = JSONObject(json.getString("extra_info"))
        assertEquals("完整活动名", extra.getString("campaign"))
        assertEquals("network", extra.getString("ad_network"))
        assertEquals("group", extra.getString("ad_group"))
        assertEquals("video", extra.getString("creative"))
    }

    @Test fun `supported formats use exact sdk spelling`() {
        for ((input, output) in mapOf("app_open" to "Splash", "INTERSTITIAL" to "Interstitial", "banner" to "Banner", "full_native" to "Native")) {
            assertEquals(output, data(input).toMmupCallbackJson(emptyMap()).getString("adType"))
        }
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0)) {
            assertTrue(runCatching { data(value = invalid).toMmupCallbackJson(emptyMap()) }.isFailure)
        }
        assertTrue(runCatching { data("unknown").toMmupCallbackJson(emptyMap()) }.isFailure)
    }

    @Test fun `gating routing and sdk errors are isolated`() {
        var enabled = false
        var impressions = 0
        var clicks = 0
        var failures = 0
        var sdk: MmupAdGateway? = object : MmupAdGateway {
            override fun onImpression(payload: JSONObject) { impressions++ }
            override fun onClick(payload: JSONObject) { clicks++; error("SDK failed") }
        }
        val dispatcher = MmupAdDispatcher({ enabled }, { sdk }, { emptyMap() }, { failures++ })
        dispatcher.report(data(), click = false)
        assertEquals(0, impressions)
        enabled = true
        dispatcher.report(data(), click = false)
        dispatcher.report(data(), click = true)
        assertEquals(1, impressions)
        assertEquals(1, clicks)
        assertEquals(1, failures)
        sdk = null
        dispatcher.report(data(), click = true)
        assertEquals(1, clicks)
    }
}
