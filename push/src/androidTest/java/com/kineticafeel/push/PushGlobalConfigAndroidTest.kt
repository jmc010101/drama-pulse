package com.kineticafeel.push

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PushGlobalConfigAndroidTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun asset(name: String) = context.assets.open("push/$name.json").bufferedReader().use { it.readText() }

    @Test fun globalOnlyUpdatePersistsWithoutCopyOrTypePolicyAndInvalidUpdatesKeepIt() = runBlocking {
        val prefs = context.getSharedPreferences("push_config_cache", 0)
        prefs.edit().clear().commit()
        try {
            val repo = PushConfigRepository(context)
            val before = repo.snapshot()
            val raw = JSONObject(asset("push_global")).put("enabled", false).put("minPushGapMinutes", 12)
            raw.getJSONObject("timer").put("serviceTimerIntervalMinutes", 45)
            repo.refreshRemote(remote(global = raw.toString()))
            val updated = repo.snapshot()
            assertFalse(updated.global.enabled)
            assertEquals(45L, updated.global.timer.serviceTimerIntervalMinutes)
            assertEquals(12L, updated.global.minPushGapMinutes)
            assertSame(before.policy, updated.policy)
            assertSame(before.content, updated.content)
            assertFalse(prefs.contains("content_json"))
            assertFalse(prefs.contains("policy_json"))
            assertEquals(updated.global, PushConfigRepository(context).snapshot().global)
            repo.refreshRemote(remote(global = "broken"))
            assertSame(updated, repo.snapshot())

            // A valid type policy must not reset the independent global kill switch.
            repo.refreshRemote(remote(policy = asset("push_policy")))
            assertEquals(updated.global, repo.snapshot().global)
            assertEquals(updated.global, PushConfigRepository(context).snapshot().global)
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun malformedPairDoesNotBlockGlobalUpdateAndMalformedGlobalDoesNotBlockPair() = runBlocking {
        val prefs = context.getSharedPreferences("push_config_cache", 0)
        prefs.edit().clear().commit()
        try {
            val repo = PushConfigRepository(context)
            val before = repo.snapshot()
            val raw = JSONObject(asset("push_global")).put("enabled", false)
            repo.refreshRemote(remote(content = "broken", policy = "broken", global = raw.toString()))
            assertFalse(repo.snapshot().global.enabled)
            assertSame(before.policy, repo.snapshot().policy)
            assertSame(before.content, repo.snapshot().content)
            val policy = JSONObject(asset("push_policy"))
            policy.getJSONObject("types").getJSONObject("check_in").put("enabled", false)
            repo.refreshRemote(remote(policy = policy.toString(), global = "broken"))
            assertFalse(repo.snapshot().policy.types.getValue("check_in").enabled)
            assertFalse(repo.snapshot().global.enabled)
            val restored = PushConfigRepository(context).snapshot()
            assertFalse(restored.global.enabled)
            assertFalse(restored.policy.types.getValue("check_in").enabled)

            // A damaged global cache falls back independently, preserving valid type policy.
            prefs.edit().putString("global_json", "broken").commit()
            val fallback = PushConfigRepository(context).snapshot()
            assertTrue(fallback.global.enabled)
            assertEquals(15L, fallback.global.timer.serviceTimerIntervalMinutes)
            assertFalse(fallback.policy.types.getValue("check_in").enabled)
        } finally { prefs.edit().clear().commit() }
    }

    private fun remote(content: String? = null, policy: String? = null, global: String? = null) = object : PushRemoteConfigProvider {
        override suspend fun contentJson() = content
        override suspend fun policyJson() = policy
        override suspend fun globalJson() = global
    }
}
