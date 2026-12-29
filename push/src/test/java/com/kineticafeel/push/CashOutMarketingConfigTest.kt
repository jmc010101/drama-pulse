package com.kineticafeel.push

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CashOutMarketingConfigTest {
    @Test fun flatEnglishFormatIsRejected() {
        val raw = """{"messages":[{"id":"cash_out_ready","title":"Flat","body":"Reward {amount2}"}]}"""
        assertNull(CashOutMarketingConfigParser.parseContentOrNull(raw))
    }

    @Test fun localizedRemoteHasPriorityAndNormalizesTagsWithoutAddingRemovedMessages() {
        val raw = """{"messages":[{"id":"cash_out_ready","locales":{
          "EN":{"title":"Remote","body":"Reward {amount2}"},
          "ZH_cn":{"title":"线上标题","body":"线上奖励 {amount2}","cta":"立即查看"}
        }}]}"""
        val remote = requireNotNull(CashOutMarketingConfigParser.parseContentOrNull(raw))
        assertEquals(listOf("cash_out_ready"), remote.variantIds)
        val chinese = contentVariants(remote).getJSONObject("cash_out_ready").getJSONObject("zh-CN")
        assertEquals("线上标题", chinese.getString("title"))
        assertEquals("立即查看", chinese.getString("cta"))
    }

    @Test fun newRemoteIdKeepsEnglishFallbackAndRejectsMalformedLocales() {
        val raw = """{"messages":[{"id":"new_copy","locales":{"en":{"title":"New","body":"Reward {amount1}"}}}]}"""
        val remote = requireNotNull(CashOutMarketingConfigParser.parseContentOrNull(raw))
        assertEquals(listOf("new_copy"), remote.variantIds)
        assertEquals(1, contentVariants(remote).getJSONObject("new_copy").length())
        assertNull(CashOutMarketingConfigParser.parseContentOrNull(raw.replace("\"en\"", "\"fr\"")))
        assertNull(CashOutMarketingConfigParser.parseContentOrNull(raw.replace("\"en\"", "\"not a tag\"")))
        val duplicate = JSONObject(raw)
        val locales = duplicate.getJSONArray("messages").getJSONObject(0).getJSONObject("locales")
        locales.put("EN", locales.getJSONObject("en"))
        assertNull(CashOutMarketingConfigParser.parseContentOrNull(duplicate.toString()))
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

    private fun contentVariants(content: CashOutMarketingContent): JSONObject = JSONObject(content.contentJson)
        .getJSONObject("types").getJSONObject("cash_out_marketing").getJSONObject("variants")

    private fun asset(name: String): String = listOf(
        File("src/main/assets/push/$name.json"), File("push/src/main/assets/push/$name.json"),
    ).first { it.isFile }.readText()

    private fun bundle(policy: String = asset("push_policy")) =
        PushConfigParser.parseBundle(asset("push_content"), policy, bundledGlobalForTest())

    private fun content() = requireNotNull(CashOutMarketingConfigParser.parseContentOrNull(asset("cash_out_marketing_content")))

    @Test fun bundledPoolUsesSharedPolicyWithUnlimitedPaidDefaults() {
        val content = content()
        val merged = bundle().withMarketingContent(content)
        val policy = merged.policy.types.getValue(PushTypeIds.CASH_OUT_MARKETING)
        assertTrue(policy.enabled)
        assertTrue(policy.rules.boolean("paidOnly", true))
        assertEquals(-1, policy.dailyLimit)
        assertEquals(PushTriggerSource.entries.toSet(), policy.triggers)
        assertEquals(22, content.variantIds.size)
        assertEquals("cash_out_ready", content.variantIds.first())
        assertEquals("weekend_cash_out", content.variantIds.last())
        content.variantIds.forEach { id ->
            val body = contentVariants(content).getJSONObject(id).getJSONObject("en").getString("body")
            assertTrue(id, body.contains("{amount1}") || body.contains("{amount2}"))
            assertFalse(id, body.contains('$'))
        }
    }

    @Test fun sharedPolicyCanDisableExpandAudienceAndSetQuotaWithoutChangingOldTypes() {
        val original = bundle()
        val root = JSONObject(asset("push_policy"))
        val marketing = root.getJSONObject("types").getJSONObject(PushTypeIds.CASH_OUT_MARKETING)
        marketing.put("enabled", false).put("dailyLimit", 5)
        marketing.getJSONObject("rules").put("paidOnly", false)
        val merged = bundle(root.toString()).withMarketingContent(content())
        val policy = merged.policy.types.getValue(PushTypeIds.CASH_OUT_MARKETING)
        assertFalse(policy.enabled)
        assertFalse(policy.rules.boolean("paidOnly", true))
        assertEquals(5, policy.dailyLimit)
        original.policy.types.filterKeys { it != PushTypeIds.CASH_OUT_MARKETING }.forEach { (id, old) ->
            assertTypePolicyEquals(old, merged.policy.types.getValue(id))
            assertEquals(original.content.types[id], merged.content.types[id])
        }
        assertEquals(original.policy.flows, merged.policy.flows)
        assertEquals(original.global, merged.global)
        marketing.remove("dailyLimit")
        assertEquals(-1, bundle(root.toString()).policy.types.getValue(PushTypeIds.CASH_OUT_MARKETING).dailyLimit)
    }

    @Test fun malformedMarketingPolicyIsRejectedAndOldQuotaSemanticsStayUnchanged() {
        for (value in listOf(-2, -1.5, Long.MAX_VALUE, "invalid")) {
            val root = JSONObject(asset("push_policy"))
            root.getJSONObject("types").getJSONObject(PushTypeIds.CASH_OUT_MARKETING).put("dailyLimit", value)
            assertTrue(runCatching { bundle(root.toString()) }.isFailure)
        }
        val root = JSONObject(asset("push_policy"))
        root.getJSONObject("types").getJSONObject("check_in").put("dailyLimit", -1)
        assertEquals(0, bundle(root.toString()).policy.types.getValue("check_in").dailyLimit)
        root.getJSONObject("types").getJSONObject(PushTypeIds.CASH_OUT_MARKETING)
            .getJSONObject("rules").put("paidOnly", "invalid")
        assertTrue(runCatching { bundle(root.toString()) }.isFailure)
    }

    @Test fun malformedContentDoesNotProduceAnOverride() {
        val raw = asset("cash_out_marketing_content")
        for (invalid in listOf(null, "", "{}", "broken", asset("push_policy"),
            JSONObject(raw).put("messages", org.json.JSONArray()).toString(),
            JSONObject(raw).put("enabled", false).toString(), raw.replace("{amount1}", "{amount3}"))) {
            assertNull(CashOutMarketingConfigParser.parseContentOrNull(invalid))
        }
        val duplicate = JSONObject(raw)
        val messages = duplicate.getJSONArray("messages")
        messages.getJSONObject(1).put("id", messages.getJSONObject(0).getString("id"))
        assertNull(CashOutMarketingConfigParser.parseContentOrNull(duplicate.toString()))
    }

    @Test fun contentUpdateKeepsSharedPolicyAndMessageOrder() {
        val root = JSONObject(asset("push_policy"))
        root.getJSONObject("types").getJSONObject(PushTypeIds.CASH_OUT_MARKETING)
            .put("enabled", false).put("dailyLimit", 3)
        val original = bundle(root.toString())
        val raw = JSONObject(asset("cash_out_marketing_content"))
        val messages = raw.getJSONArray("messages")
        raw.put("messages", org.json.JSONArray().put(messages.getJSONObject(1)).put(messages.getJSONObject(0)))
        val updated = original.withMarketingContent(requireNotNull(CashOutMarketingConfigParser.parseContentOrNull(raw.toString())))
        val policy = updated.policy.types.getValue(PushTypeIds.CASH_OUT_MARKETING)
        assertFalse(policy.enabled)
        assertEquals(3, policy.dailyLimit)
        assertEquals(listOf("withdrawal_processing", "cash_out_ready"), policy.variantIds)
    }

    @Test fun missingMarketingPolicyDoesNotInventDeliverySettings() {
        val root = JSONObject(asset("push_policy"))
        root.getJSONObject("types").remove(PushTypeIds.CASH_OUT_MARKETING)
        root.getJSONObject("flows").remove("main_fallback")
        root.put("flowOrder", org.json.JSONArray().put("main").put("retention"))
        val base = bundle(root.toString())
        assertSame(base, base.withMarketingContent(content()))
    }
}
