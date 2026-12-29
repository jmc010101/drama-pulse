package com.kineticafeel.push

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PushGlobalConfigTest {
    private fun asset(name: String): String = listOf(File("src/main/assets/push/$name.json"),
        File("push/src/main/assets/push/$name.json")).first { it.isFile }.readText()

    @Test fun globalDefaultsRemainSeparateAndTimerChecksEveryNonRetentionType() {
        val global = bundledGlobalForTest()
        assertTrue(global.enabled)
        assertEquals(120, global.quietStartMinutes)
        assertEquals(480, global.quietEndMinutes)
        assertEquals(5L, global.minPushGapMinutes)
        assertTrue(global.timer.enabled)
        assertEquals(15L, global.timer.serviceTimerIntervalMinutes)
        val policyJson = asset("push_policy")
        assertFalse(JSONObject(policyJson).has("global"))
        val bundle = PushConfigParser.parseBundle(asset("push_content"), policyJson, global)
        for (source in listOf(PushTriggerSource.PERIODIC_WORK, PushTriggerSource.SERVICE_TIMER)) {
            val periodicTypes = bundle.policy.flows.filter { source in it.triggers }
                .flatMap { it.typeIds }.filter { source in bundle.policy.types.getValue(it).triggers }
            assertEquals(listOf("check_in", "withdraw_sprint", "treasure_chest", "new_episodes", "cash_out_marketing"), periodicTypes)
        }
        assertEquals(setOf(PushTriggerSource.FCM), bundle.policy.types.getValue("retention").triggers)
        assertTrue(bundle.policy.flows.last().onlyIfNoPriorDelivery)
    }

    @Test fun intervalSwitchAndGlobalSwitchAreIndependent() {
        val raw = JSONObject(asset("push_global"))
        raw.put("minPushGapMinutes", 10)
        raw.getJSONObject("timer").put("serviceTimerIntervalMinutes", 45).put("enabled", false)
        val parsed = PushConfigParser.parseGlobal(raw.toString())
        assertTrue(parsed.enabled)
        assertFalse(parsed.timer.enabled)
        assertEquals(45L, parsed.timer.serviceTimerIntervalMinutes)
        assertEquals(10L, parsed.minPushGapMinutes)
        raw.put("enabled", false)
        raw.getJSONObject("timer").put("enabled", true)
        val disabled = PushConfigParser.parseGlobal(raw.toString())
        assertFalse(disabled.enabled)
        assertTrue(disabled.timer.enabled)
    }

    @Test fun globalSchemaUsesMinuteCooldownAndNeedsNoTimezoneField() {
        val raw = JSONObject(asset("push_global"))
        assertFalse(raw.getJSONObject("quietHours").has("timezone"))
        assertFalse(raw.has("minIntervalSeconds"))
        raw.remove("minPushGapMinutes")
        assertEquals(5L, PushConfigParser.parseGlobal(raw.toString()).minPushGapMinutes)
        for ((configured, expected) in listOf(-1 to 0L, 0 to 0L, 10 to 10L, 2000 to 1440L)) {
            raw.put("minPushGapMinutes", configured)
            assertEquals(expected, PushConfigParser.parseGlobal(raw.toString()).minPushGapMinutes)
        }
    }

    @Test fun malformedTimerIsRejected() {
        for (value in listOf(0, 14, -1, 15.5, "bad", Long.MAX_VALUE)) {
            val raw = JSONObject(asset("push_global"))
            raw.getJSONObject("timer").put("serviceTimerIntervalMinutes", value)
            assertTrue("$value", runCatching { PushConfigParser.parseGlobal(raw.toString()) }.isFailure)
        }
        val raw = JSONObject(asset("push_global"))
        raw.getJSONObject("timer").put("enabled", "bad")
        assertTrue(runCatching { PushConfigParser.parseGlobal(raw.toString()) }.isFailure)
    }
}
