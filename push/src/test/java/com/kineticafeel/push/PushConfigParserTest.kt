package com.kineticafeel.push

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PushConfigParserTest {
    private fun bundled(): PushConfigBundle {
        val directory = listOf(File("src/main/assets/push"), File("push/src/main/assets/push"))
            .first { it.isDirectory }
        return PushConfigParser.parseBundle(
            File(directory, "push_content.json").readText(),
            File(directory, "push_policy.json").readText(),
            bundledGlobalForTest(),
        )
    }

    private fun policyAsset(): JSONObject {
        val directory = listOf(File("src/main/assets/push"), File("push/src/main/assets/push"))
            .first { it.isDirectory }
        return JSONObject(File(directory, "push_policy.json").readText())
    }

    private fun parsePolicy(policy: JSONObject): PushPolicyConfig {
        val directory = listOf(File("src/main/assets/push"), File("push/src/main/assets/push"))
            .first { it.isDirectory }
        return PushConfigParser.parseBundle(File(directory, "push_content.json").readText(), policy.toString(), bundledGlobalForTest()).policy
    }

    @Test fun bundledFlowPriorityAndFallbackGuardAreExplicit() {
        val flows = bundled().policy.flows
        assertEquals(listOf("main", "retention", "main_fallback"), flows.map { it.id })
        assertEquals(listOf("check_in", "withdraw_sprint", "treasure_chest", "new_episodes"), flows[0].typeIds)
        assertFalse(flows[0].onlyIfNoPriorDelivery)
        assertFalse(flows[1].onlyIfNoPriorDelivery)
        assertEquals(listOf("cash_out_marketing"), flows[2].typeIds)
        assertTrue(flows[2].onlyIfNoPriorDelivery)
        assertFalse(flows[2].canRunAfter(mapOf("main" to 0, "retention" to 1)))
    }

    @Test fun arrayOrderControlsFlowsAndTypesRegardlessOfObjectKeyOrder() {
        val root = policyAsset()
        root.put("flowOrder", JSONArray(listOf("main_fallback", "retention", "main")))
        root.getJSONObject("flows").getJSONObject("main")
            .put("priority", JSONArray(listOf("new_episodes", "check_in")))
        root.getJSONObject("flows").getJSONObject("main_fallback").put("onlyIfNoPriorDelivery", false)
        val flows = parsePolicy(root).flows
        assertEquals(listOf("main_fallback", "retention", "main"), flows.map { it.id })
        assertEquals(listOf("new_episodes", "check_in"), flows.last().typeIds)
        assertTrue(flows.first().canRunAfter(mapOf("earlier" to 1)))
    }

    @Test fun additionalFallbackUsesTheSameConfiguredGuardWithoutMarketingSpecialCases() {
        val root = policyAsset()
        root.getJSONObject("flows").put("second_fallback", JSONObject()
            .put("triggers", JSONArray(listOf("FCM")))
            .put("priority", JSONArray(listOf("check_in")))
            .put("maxPerTrigger", 1).put("onlyIfNoPriorDelivery", true))
        root.getJSONArray("flowOrder").put("second_fallback")
        val flow = parsePolicy(root).flows.last()
        assertEquals("second_fallback", flow.id)
        assertTrue(flow.canRunAfter(mapOf("main" to 0, "main_fallback" to 0)))
        assertFalse(flow.canRunAfter(mapOf("main" to 0, "main_fallback" to 1)))
    }

    @Test fun rejectsIncompleteDuplicateUnknownAndMalformedFlowOrder() {
        val invalidOrders = listOf(
            JSONArray(), JSONArray(listOf("main", "retention")),
            JSONArray(listOf("main", "retention", "main_fallback", "main")),
            JSONArray(listOf("main", "retention", "missing")),
            JSONArray(listOf("main", "retention", 3)),
        )
        invalidOrders.forEach { order ->
            assertTrue(runCatching { parsePolicy(policyAsset().put("flowOrder", order)) }.isFailure)
        }
        val missing = policyAsset().also { it.remove("flowOrder") }
        assertTrue(runCatching { parsePolicy(missing) }.isFailure)
    }

    @Test fun rejectsInvalidTypePriorityAndGuard() {
        listOf(JSONArray(), JSONArray(listOf("check_in", "check_in")), JSONArray(listOf("unknown"))).forEach { priority ->
            val root = policyAsset()
            root.getJSONObject("flows").getJSONObject("main").put("priority", priority)
            assertTrue(runCatching { parsePolicy(root) }.isFailure)
        }
        val root = policyAsset()
        root.getJSONObject("flows").getJSONObject("main_fallback").put("onlyIfNoPriorDelivery", "invalid")
        assertTrue(runCatching { parsePolicy(root) }.isFailure)
    }

    @Test fun specialWithdrawCheckInUsesSharedThresholdsAndLocalizedBranchForAllThreeMarkets() {
        val bundle = bundled()
        val rules = bundle.policy.types.getValue("check_in").rules.child("specialWithdraw")
        assertEquals(2, rules.int("minAccountAgeDays", -1))
        assertEquals(100.0, rules.double("minBalanceBrl", -1.0), 0.0)
        val variants = bundle.content.types.getValue("check_in").variants
        for ((locale, key) in mapOf("en-US" to "en", "pt-BR" to "pt-BR", "id-ID" to "id")) {
            val actual = bundle.content.resolve("check_in", "br_high_balance", locale, emptyMap())?.second
            assertEquals(variants.getValue("br_high_balance").getValue(key), actual)
            assertFalse(actual == variants.getValue("default").getValue(key))
        }
    }

    @Test
    fun regionalMenuChoicesReuseSharedCopy() {
        val content = bundled().content
        for ((regional, shared) in mapOf("en-CA" to "en", "en-GB" to "en", "en-001" to "en",
            "es-MX" to "es", "zh-HK" to "zh-TW", "ar-SA" to "ar", "sw-TZ" to "sw")) {
            content.types.forEach { (typeId, type) -> type.variants.forEach { (variant, _) ->
                val expected = content.resolve(typeId, variant, shared, emptyMap())?.second
                assertTrue(expected != null)
                assertEquals(regional, expected, content.resolve(typeId, variant, regional, emptyMap())?.second)
            } }
        }
    }

    @Test
    fun everyBundledVariantHasIndonesianCopyAndInterpolatesWithdrawAmount() {
        val content = bundled().content
        content.types.forEach { (typeId, type) ->
            type.variants.forEach { (variant, locales) ->
                val expected = requireNotNull(locales["id"]) { "$typeId/$variant missing Indonesian" }
                assertEquals(expected, content.resolve(typeId, variant, "id-ID", emptyMap())?.second)
                assertEquals("Lihat sekarang", expected.cta)
            }
        }
        val copy = content.resolve("withdraw_sprint", "default", "id", mapOf("episodes" to "18", "amount" to "Rp1.000"))?.second
        assertEquals("Tonton 18 episode lagi untuk menarik Rp1.000", copy?.title)
        assertEquals(copy?.title, copy?.compactText)
    }

    @Test
    fun olderRemoteContentKeepsItsCopyAndUsesBundledMissingLanguages() {
        val bundled = bundled().content
        val remote = PushConfigParser.parseBundle(contentJson(), policyJson(), bundledGlobalForTest()).content
        val merged = remote.withFallbackLocales(bundled)
        assertEquals(remote.types.keys, merged.types.keys)
        assertEquals(setOf("default"), merged.types.getValue("check_in").variants.keys)
        assertEquals("Withdraw R$100", merged.resolve("check_in", "default", "en", mapOf("amount" to "R$100"))?.second?.title)
        assertEquals("Jangan lupa check-in hari ini!", merged.resolve("check_in", "default", "id-ID", emptyMap())?.second?.title)
    }

    @Test
    fun remoteIndonesianCopyHasPriorityRegardlessOfTagCase() {
        val local = bundled().content
        val remoteJson = JSONObject(contentJson()).apply {
            getJSONObject("types").getJSONObject("check_in").getJSONObject("variants")
                .getJSONObject("default").put("ID", JSONObject().put("title", "Pesan dari server").put("body", "Isi"))
        }.toString()
        val merged = PushConfigParser.parseBundle(remoteJson, policyJson(), bundledGlobalForTest()).content.withFallbackLocales(local)
        assertEquals("Pesan dari server", merged.resolve("check_in", "default", "id-ID", emptyMap())?.second?.title)
    }

    @Test
    fun parsesBundleAndInterpolatesLocalizedCopy() {
        val bundle = PushConfigParser.parseBundle(contentJson(), policyJson(), bundledGlobalForTest())

        assertEquals(listOf(PushTypeIds.CHECK_IN), bundle.policy.flows.single().typeIds)
        assertEquals(5L, bundle.global.minPushGapMinutes)
        val resolved = bundle.content.resolve(
            typeId = PushTypeIds.CHECK_IN,
            variant = "default",
            localeTag = "pt-BR",
            arguments = mapOf("amount" to "R$100"),
        )
        assertEquals("Saque R$100", resolved?.second?.title)
        assertEquals("Ver agora", resolved?.second?.cta)

        val simplifiedChinese = bundle.content.resolve(
            typeId = PushTypeIds.CHECK_IN,
            variant = "default",
            localeTag = "ZH-cn",
            arguments = mapOf("amount" to "100 美元"),
        )
        assertEquals("提现 100 美元", simplifiedChinese?.second?.title)
        assertEquals("立即查看", simplifiedChinese?.second?.cta)

        val unsupportedLocale = bundle.content.resolve(
            typeId = PushTypeIds.CHECK_IN,
            variant = "default",
            localeTag = "fr",
            arguments = mapOf("amount" to "$100"),
        )
        assertEquals("Withdraw $100", unsupportedLocale?.second?.title)
    }

    @Test
    fun rejectsUnknownPushType() {
        val badContent = contentJson().replace("\"check_in\"", "\"type_3\"")
        val error = runCatching { PushConfigParser.parseBundle(badContent, policyJson(), bundledGlobalForTest()) }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun supportsNewEpisodesAtTheEndOfPeriodicMainFlow() {
        val bundle = PushConfigParser.parseBundle(contentWithNewEpisodes(), policyWithNewEpisodes(), bundledGlobalForTest())

        val flow = bundle.policy.flows.single()
        assertEquals(listOf(PushTypeIds.CHECK_IN, PushTypeIds.NEW_EPISODES), flow.typeIds)
        assertTrue(PushTriggerSource.PERIODIC_WORK in flow.triggers)
        assertEquals(
            "New drama episodes & rewards waiting",
            bundle.content.resolve(PushTypeIds.NEW_EPISODES, "default", "en", emptyMap())?.second?.title,
        )
    }

    @Test
    fun tasksUsesSettingsAfterTwoDeniedRequests() {
        assertEquals(
            PushPermissionAction.REQUEST_SYSTEM,
            resolveTaskPermissionAction(granted = false, runtimePermissionRequired = true, denialCount = 1),
        )
        assertEquals(
            PushPermissionAction.OPEN_SETTINGS,
            resolveTaskPermissionAction(granted = false, runtimePermissionRequired = true, denialCount = 2),
        )
        assertEquals(
            PushPermissionAction.NONE,
            resolveTaskPermissionAction(granted = true, runtimePermissionRequired = true, denialCount = 9),
        )
    }

    private fun contentWithNewEpisodes(): String = JSONObject(contentJson()).apply {
        getJSONObject("types").put(
            PushTypeIds.NEW_EPISODES,
            JSONObject(
                """
                {
                  "template": "reward_v1",
                  "icon": "reminder",
                  "variants": {
                    "default": {
                      "en": {
                        "title": "New drama episodes & rewards waiting",
                        "body": "Watch episodes to build your withdrawable balance"
                      }
                    }
                  }
                }
                """.trimIndent()
            ),
        )
    }.toString()

    private fun policyWithNewEpisodes(): String = JSONObject(policyJson()).apply {
        getJSONObject("flows").getJSONObject("main").apply {
            put("triggers", JSONArray().put(PushTriggerSource.PERIODIC_WORK.name).put("FCM"))
            getJSONArray("priority").put(PushTypeIds.NEW_EPISODES)
        }
        getJSONObject("types").put(
            PushTypeIds.NEW_EPISODES,
            JSONObject(
                """
                {
                  "enabled": true,
                  "triggers": ["PERIODIC_WORK", "FCM"],
                  "dailyLimit": 1,
                  "slot": "new_episodes",
                  "destination": "home"
                }
                """.trimIndent()
            ),
        )
    }.toString()

    private fun contentJson() =
        """
        {
          "types": {
            "check_in": {
              "template": "reward_v1",
              "icon": "check_in",
              "variants": {
                "default": {
                  "en": { "title": "Withdraw {amount}", "body": "Body", "cta": "View now" },
                  "zh-CN": { "title": "提现 {amount}", "body": "正文", "cta": "立即查看" },
                  "pt-BR": { "title": "Saque {amount}", "body": "Texto", "cta": "Ver agora" }
                }
              }
            }
          }
        }
        """.trimIndent()

    private fun policyJson() =
        """
        {
          "flowOrder": ["main"],
          "flows": {
            "main": {
              "triggers": ["FCM"],
              "priority": ["check_in"],
              "maxPerTrigger": 1
            }
          },
          "types": {
            "check_in": {
              "enabled": true,
              "triggers": ["FCM"],
              "dailyLimit": 1,
              "slot": "check_in",
              "destination": "tasks",
              "rules": { "specialWithdraw": { "minAccountAgeDays": 2 } }
            }
          }
        }
        """.trimIndent()
}
