package com.kineticafeel.push

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PushMainFallbackTest {
    @Test fun marketingCopyResolvesRegionalLocalesAndUnknownLanguageFallsBackToEnglish() {
        val file = listOf(File("src/main/assets/push/cash_out_marketing_content.json"),
            File("push/src/main/assets/push/cash_out_marketing_content.json")).first { it.isFile }
        val messages = JSONObject(file.readText()).getJSONArray("messages")
        val variants = JSONObject()
        val ids = (0 until messages.length()).map { index ->
            val message = messages.getJSONObject(index)
            message.getString("id").also { variants.put(it, message.getJSONObject("locales")) }
        }
        val contentJson = JSONObject().put("types", JSONObject().put(PushTypeIds.CASH_OUT_MARKETING,
            JSONObject().put("template", "reward_v1").put("variants", variants))).toString()
        val content = bundled().withMarketingContent(fallback().copy(contentJson = contentJson, variantIds = ids)).content
        val args = mapOf("amount1" to "R$516", "amount2" to "R$1.548")
        for ((regional, base) in mapOf("en-CA" to "en", "en-001" to "en", "es-MX" to "es",
            "zh-HK" to "zh-TW", "sw-TZ" to "sw", "ar-SA" to "ar", "ar-AE" to "ar", "xx-ZZ" to "en")) {
            for (id in ids) {
                val expected = content.resolve(PushTypeIds.CASH_OUT_MARKETING, id, base, args)!!.second
                val actual = content.resolve(PushTypeIds.CASH_OUT_MARKETING, id, regional, args)!!.second
                assertEquals("$id/$regional", expected, actual)
                assertFalse(actual.body.contains("{amount"))
            }
        }
        assertNotEquals(
            content.resolve(PushTypeIds.CASH_OUT_MARKETING, ids[0], "pt-BR", args)!!.second,
            content.resolve(PushTypeIds.CASH_OUT_MARKETING, ids[0], "pt-PT", args)!!.second,
        )
    }

    private fun bundled(): PushConfigBundle {
        val dir = listOf(File("src/main/assets/push"), File("push/src/main/assets/push")).first { it.isDirectory }
        return PushConfigParser.parseBundle(File(dir, "push_content.json").readText(), File(dir, "push_policy.json").readText(), bundledGlobalForTest())
    }

    private fun fallback(): CashOutMarketingContent {
        // Deliberately opposite to object-key order: array order must survive JSON parsing.
        val ids = listOf("z_first", "a_second")
        val variants = JSONObject()
        ids.forEach { variants.put(it, JSONObject().put("en", JSONObject().put("title", it).put("body", "Reward {amount1} / {amount2}"))) }
        return CashOutMarketingContent(
            JSONObject().put("types", JSONObject().put(PushTypeIds.CASH_OUT_MARKETING,
                JSONObject().put("template", "reward_v1").put("variants", variants))).toString(),
            ids,
        )
    }

    @Test fun marketingContentKeepsAllConfiguredFlowSettings() {
        val base = bundled()
        val merged = base.withMarketingContent(fallback())
        assertEquals(base.global, merged.global)
        val main = merged.policy.flows.first { it.id == "main" }
        assertEquals(base.policy.flows.first { it.id == "main" }, main)
        assertEquals(base.policy.flows, merged.policy.flows)
        assertEquals("main_fallback", merged.policy.flows.last().id)
        assertEquals(base.policy.flows.first { it.id == "retention" }, merged.policy.flows.first { it.id == "retention" })
        assertEquals(listOf("z_first", "a_second"), merged.policy.types.getValue(PushTypeIds.CASH_OUT_MARKETING).variantIds)
        val copy = merged.content.resolve(PushTypeIds.CASH_OUT_MARKETING, "z_first", "en", mapOf("amount1" to "$100", "amount2" to "$300"))!!.second
        assertEquals("Reward $100 / $300", copy.body)
    }

    @Test fun mainSuccessSuppressesFallbackEvenWhenCooldownIsZeroAndMainAllowsTwo() {
        val base = bundled().let { it.copy(
            global = it.global.copy(minPushGapMinutes = 0),
            policy = it.policy.copy(flows = it.policy.flows.map { flow -> flow.copy(maxPerTrigger = 2) }),
        ) }
        val flow = base.withMarketingContent(fallback()).policy.flows.first { it.onlyIfNoPriorDelivery }
        assertFalse(flow.canRunAfter(mapOf("main" to 1)))
        assertFalse(flow.canRunAfter(mapOf("main" to 2)))
        assertTrue(flow.canRunAfter(mapOf("main" to 0)))
        assertTrue(flow.canRunAfter(emptyMap()))
    }

    @Test fun anyPriorFlowSuccessSuppressesMarketingEvenAtZeroCooldown() {
        val base = bundled().let { it.copy(global = it.global.copy(minPushGapMinutes = 0)) }
        val merged = base.withMarketingContent(fallback())
        val marketing = merged.policy.flows.last()
        assertFalse(marketing.canRunAfter(mapOf("main" to 0, "retention" to 1)))
        assertFalse(marketing.canRunAfter(mapOf("main" to 0, "other_existing_flow" to 1)))
        assertTrue(marketing.canRunAfter(mapOf("main" to 0, "retention" to 0)))
        // The new guard applies only to marketing; existing flows keep their own behavior.
        merged.policy.flows.dropLast(1).forEach {
            assertTrue(it.canRunAfter(mapOf("main" to 1, "retention" to 1)))
        }
    }

    @Test fun unlimitedQuotaDoesNotDisableTheTypeOrChangeOldZeroSemantics() {
        val merged = bundled().withMarketingContent(fallback())
        val policy = merged.policy.types.getValue(PushTypeIds.CASH_OUT_MARKETING)
        assertEquals(-1, policy.dailyLimit)
        assertFalse(policy.dailyQuotaReached(0))
        assertFalse(policy.dailyQuotaReached(Int.MAX_VALUE))
        assertTrue(policy.copy(dailyLimit = 0).dailyQuotaReached(0))
        assertFalse(policy.copy(dailyLimit = 2).dailyQuotaReached(1))
        assertTrue(policy.copy(dailyLimit = 2).dailyQuotaReached(2))
        assertTrue(merged.policy.types.getValue(PushTypeIds.CHECK_IN).dailyQuotaReached(1))
    }

    @Test fun sharedDisabledPolicyAndHomeDestinationAreApplied() {
        val base = bundled()
        val typeId = PushTypeIds.CASH_OUT_MARKETING
        val configured = base.copy(policy = base.policy.copy(types = base.policy.types +
            (typeId to base.policy.types.getValue(typeId).copy(enabled = false, dailyLimit = 3))))
        val policy = configured.withMarketingContent(fallback()).policy.types.getValue(typeId)
        assertFalse(policy.enabled)
        assertEquals(3, policy.dailyLimit)
        assertEquals(PushDestination.HOME, policy.destination)
        assertTrue(policy.rules.boolean("paidOnly"))
    }

    @Test fun repeatedContentMergeDoesNotReorderFlowsOrOverrideTheirConditions() {
        val once = bundled().withMarketingContent(fallback())
        val configured = once.copy(policy = once.policy.copy(flows = once.policy.flows.reversed().map {
            it.copy(onlyIfNoPriorDelivery = false)
        }))
        val twice = configured.withMarketingContent(fallback())
        assertEquals(configured, twice)
    }
}
