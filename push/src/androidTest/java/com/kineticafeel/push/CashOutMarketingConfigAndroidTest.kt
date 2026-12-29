package com.kineticafeel.push

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Exercise Android's regex and JSON implementations, not their desktop JVM replacements. */
class CashOutMarketingConfigAndroidTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun asset(name: String) = context.assets.open("push/$name.json").bufferedReader().use { it.readText() }

    @Test fun bundledConfigLoadsAndJoinsTheMainFallbackOnAndroid() {
        val raw = asset("cash_out_marketing_content")
        val content = requireNotNull(CashOutMarketingConfigParser.parseContentOrNull(raw) { throw it })
        assertEquals(22, content.variantIds.size)
        assertEquals("cash_out_ready", content.variantIds.first())
        assertNull(CashOutMarketingConfigParser.parseContentOrNull(raw.replace("{amount1}", "{amount3}")))
        val bundle = PushConfigParser.parseBundle(asset("push_content"), asset("push_policy"), PushConfigParser.parseGlobal(asset("push_global"))).withMarketingContent(content)
        val config = bundle.policy.types.getValue(PushTypeIds.CASH_OUT_MARKETING)
        assertTrue(config.enabled)
        assertTrue(config.rules.boolean("paidOnly", true))
        assertEquals(-1, config.dailyLimit)
        assertTrue(PushTriggerSource.APP_BACKGROUND in config.triggers)
        val flow = bundle.policy.flows.single { it.id == "main_fallback" }
        assertEquals(listOf(PushTypeIds.CASH_OUT_MARKETING), flow.typeIds)
        assertTrue(flow.onlyIfNoPriorDelivery)
        assertFalse(flow.canRunAfter(mapOf("main" to 0, "retention" to 1)))
        assertTrue(flow.canRunAfter(mapOf("main" to 0, "retention" to 0)))
        val copy = requireNotNull(bundle.content.resolve(
            PushTypeIds.CASH_OUT_MARKETING, "cash_out_ready", "zh-CN",
            mapOf("amount1" to "USD 100", "amount2" to "USD 300"),
        )).second
        assertTrue(copy.body.contains("USD 300"))
        assertFalse(copy.body.contains("{amount"))
    }

    @Test fun androidUsesExplicitFlowOrderAndConfiguredFallbackGuard() {
        val root = JSONObject(asset("push_policy"))
        root.put("flowOrder", org.json.JSONArray(listOf("retention", "main", "main_fallback")))
        val content = requireNotNull(CashOutMarketingConfigParser.parseContentOrNull(asset("cash_out_marketing_content")))
        val bundle = PushConfigParser.parseBundle(asset("push_content"), root.toString(), PushConfigParser.parseGlobal(asset("push_global"))).withMarketingContent(content)
        assertEquals(listOf("retention", "main", "main_fallback"), bundle.policy.flows.map { it.id })
        assertFalse(bundle.policy.flows.last().canRunAfter(mapOf("retention" to 1)))
        root.getJSONObject("flows").getJSONObject("main_fallback").put("onlyIfNoPriorDelivery", false)
        val updated = PushConfigParser.parseBundle(asset("push_content"), root.toString(), PushConfigParser.parseGlobal(asset("push_global"))).withMarketingContent(content)
        assertTrue(updated.policy.flows.last().canRunAfter(mapOf("retention" to 1)))
    }

    @Test fun policyOnlyRemoteUpdateWorksPersistsAndSurvivesContentOnlyOrInvalidUpdates() = runBlocking {
        val prefs = context.getSharedPreferences("push_config_cache", 0)
        prefs.edit().clear().commit()
        try {
            val repo = PushConfigRepository(context)
            val before = repo.snapshot()
            val policy = JSONObject(asset("push_policy"))
            policy.getJSONObject("types").getJSONObject(PushTypeIds.CASH_OUT_MARKETING)
                .put("enabled", false).put("dailyLimit", 3).getJSONObject("rules").put("paidOnly", false)
            repo.refreshRemote(remote(policy = policy.toString()))
            val updated = repo.snapshot()
            val marketing = updated.policy.types.getValue(PushTypeIds.CASH_OUT_MARKETING)
            assertFalse(marketing.enabled)
            assertEquals(3, marketing.dailyLimit)
            assertFalse(marketing.rules.boolean("paidOnly", true))
            assertEquals(before.content, updated.content)
            assertEquals(before.policy.flows, updated.policy.flows)
            before.policy.types.filterKeys { it != PushTypeIds.CASH_OUT_MARKETING }.forEach { (id, value) ->
                assertTypePolicyEquals(value, updated.policy.types.getValue(id))
            }
            val restored = PushConfigRepository(context).snapshot()
            assertEquals(updated.content, restored.content)
            assertPolicyEquals(updated.policy, restored.policy)

            repo.refreshRemote(remote(policy = "{invalid"))
            assertSame(updated, repo.snapshot())
            val content = JSONObject(asset("push_content"))
            content.getJSONObject("types").getJSONObject("check_in").getJSONObject("variants")
                .getJSONObject("default").getJSONObject("en").put("title", "Remote check-in copy")
            repo.refreshRemote(remote(content = content.toString()))
            assertPolicyEquals(updated.policy, repo.snapshot().policy)
            assertEquals("Remote check-in copy", repo.snapshot().content.resolve("check_in", "default", "en", emptyMap())?.second?.title)
        } finally {
            prefs.edit().clear().commit()
        }
    }

    private fun assertPolicyEquals(expected: PushPolicyConfig, actual: PushPolicyConfig) {
        assertEquals(expected.flows, actual.flows)
        assertEquals(expected.types.keys, actual.types.keys)
        expected.types.forEach { (id, type) -> assertTypePolicyEquals(type, actual.types.getValue(id)) }
    }

    private fun assertTypePolicyEquals(expected: PushTypePolicy, actual: PushTypePolicy) {
        // Rules intentionally have reference equality; compare their configured values separately.
        assertEquals(expected.copy(rules = actual.rules), actual)
        for (key in listOf("paidOnly", "requireReady")) {
            assertEquals(expected.rules.boolean(key, true), actual.rules.boolean(key, true))
        }
        for (key in listOf("minRemainingDraws", "hours24", "hours48")) {
            assertEquals(expected.rules.int(key, -1), actual.rules.int(key, -1))
        }
        val expectedSpecial = expected.rules.child("specialWithdraw")
        val actualSpecial = actual.rules.child("specialWithdraw")
        assertEquals(expectedSpecial.int("minAccountAgeDays", -1), actualSpecial.int("minAccountAgeDays", -1))
        assertEquals(expectedSpecial.double("minBalanceBrl", -1.0), actualSpecial.double("minBalanceBrl", -1.0), 0.0)
    }

    private fun remote(content: String? = null, policy: String? = null) = object : PushRemoteConfigProvider {
        override suspend fun contentJson(): String? = content
        override suspend fun policyJson(): String? = policy
    }
}
