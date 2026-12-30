package com.kineticafeel.shortdrama.ad

import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 用同一份内存存储模拟升级和重启，不触碰真实广告开关或埋点。 */
class RemaxClickProtectionTest {
    private val preferences = FakeSharedPreferences()
    private val events = mutableListOf<Pair<String, Map<String, Any>>>()
    private var date = LocalDate.of(2026, 1, 1)
    private var remote: String? = null
    private var blocks = 0
    private val fields = mapOf("session_id" to "frame", "ad_unit_name" to "unit", "banner_session_id" to "container")

    private fun create() = RemaxClickProtection(
        preferences = preferences,
        readValue = { key ->
            assertEquals("adClickProtectionConfig", key)
            remote
        },
        report = { name, params -> events += name to params },
        today = { date },
        onBlocked = { blocks++ },
    )

    @Test fun defaultsOffAndOnlyCountsTheEnabledChannel() {
        val protection = create()
        repeat(5) {
            protection.click(fields, paid = false)
            protection.click(fields, paid = true)
        }
        // 渠道配置在运行中生效，付费渠道的开关和阈值不能借给自然渠道。
        remote = """{"natural":{"protection_enabled":false},"paid":{"protection_enabled":true,"threshold":2}}"""
        repeat(3) { protection.click(fields, paid = false) }
        protection.click(fields, paid = true)
        assertFalse(protection.isBlocked)
        assertTrue(events.isEmpty())
        protection.click(fields, paid = true)
        assertTrue(protection.isBlocked)
        assertEquals(remote, preferences.getString("adClickProtectionConfigRemote", null))
        assertEquals(listOf("ad_repeat_click", "ad_abnormal_click"), events.map { it.first })
    }

    @Test fun invalidSuffixCannotEnableAnImmediateBlockOrReplaceTheCache() {
        val protection = create()
        val valid = """{"natural":{"protection_enabled":false}}"""
        remote = valid
        protection.click(fields, paid = false)
        remote = """{"natural":{"threshold":1}} trailing"""
        protection.click(fields, paid = false)
        assertFalse(protection.isBlocked)
        assertEquals(valid, preferences.getString("adClickProtectionConfigRemote", null))
    }

    @Test fun partialOnlineConfigUsesLegacyChannelAndThresholdDefaults() {
        remote = """{"paid":{"threshold":2}}"""
        val protection = create()
        repeat(2) { protection.click(fields, paid = false) }
        assertFalse(protection.isBlocked)
        protection.click(fields, paid = false)
        assertTrue(protection.isBlocked)
        date = date.plusDays(1)
        repeat(2) { protection.click(fields, paid = true) }
        assertTrue(protection.isBlocked)
        assertEquals(2, blocks)
    }

    @Test fun restoresOldConfigAndCountsEachBannerFrameAndUnitSeparately() {
        // 线上损坏时保留旧缓存。启用且缺次数时用旧模型默认的 3 次。
        val config = """{"natural":{"protection_enabled":true}}"""
        preferences.edit().putString("adClickProtectionConfigRemote", config).apply()
        remote = "{"
        val protection = create()
        protection.click(fields, paid = false)
        protection.click(fields + ("session_id" to "refresh"), paid = false)
        protection.click(fields + ("ad_unit_name" to "another"), paid = false)
        repeat(3) { protection.click(fields - "session_id", paid = false) }
        assertTrue(events.isEmpty())
        repeat(3) { protection.click(fields, paid = false) }
        assertEquals(config, preferences.getString("adClickProtectionConfigRemote", null))
        val params = mapOf("ad_unique_id" to "frame_unit", "click_count" to 3, "threshold" to 3)
        assertEquals(
            listOf(
                "ad_repeat_click" to params + ("click_count" to 2),
                "ad_repeat_click" to params,
                "ad_abnormal_click" to params,
            ),
            events,
        )
        assertEquals(1, blocks)
    }

    @Test fun usesReportedIdentityAndRestoresTheBlockOnlyUntilMidnight() {
        remote = """{"natural":{"protection_enabled":true,"threshold":"2"}}"""
        val protection = create()
        val click = fields + ("ad_unique_id" to "reported")
        protection.click(click, paid = false)
        date = date.plusDays(1)
        protection.click(click, paid = false)
        assertTrue(events.isEmpty())
        protection.click(click, paid = false)
        assertEquals("reported", events.last().second["ad_unique_id"])
        // 关闭线上开关不提前解封，重启不再次触发停播通知。
        remote = """{"natural":{"protection_enabled":false}}"""
        val restored = create()
        assertTrue(restored.isBlocked)
        assertEquals(1, blocks)
        date = date.plusDays(1)
        assertFalse(restored.isBlocked)
        repeat(4) { restored.click(click, paid = false) }
        assertEquals(1, blocks)
        assertFalse(create().isBlocked)
    }
}
