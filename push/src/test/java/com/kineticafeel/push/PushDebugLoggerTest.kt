package com.kineticafeel.push

import android.util.Log
import org.junit.Assert.*
import org.junit.Test

class PushDebugLoggerTest {
    private val logger = PushDebugLogger("CashDramaPush")
    private val source = "source" to PushTriggerSource.APP_BACKGROUND

    @Test fun successfulDispatchKeepsShortSkipReasonsAndHighlightsHitAndDelivery() {
        val events = listOf(
            "scene" to listOf("name" to "app_background"),
            "trigger_received" to listOf(source),
            "policy" to listOf(source, "min_interval_seconds" to 0),
            "type_skip" to listOf("type" to "check_in", "reason" to "daily_limit"),
            "type_eligible" to listOf(source, "type" to "treasure_chest", "variant" to "default", "daily_count" to 0),
            "display" to listOf(source, "type" to "treasure_chest", "variant" to "default",
                "body" to "Reward USD 100", "locale" to "en", "push_id" to "sent-id"),
            "flow_complete" to listOf("flow" to "main", "displayed_count" to 1),
            "flow_skip" to listOf("flow" to "main_fallback", "types" to "cash_out_marketing", "reason" to "prior_flow_already_sent"),
            "trigger_complete" to listOf(source, "displayed_types" to "treasure_chest"),
        )
        val lines = events.mapNotNull { (event, fields) -> logger.format(event, fields, false) }
        assertEquals(4, lines.size)
        assertEquals("[推送未命中] 类型=签到提醒 原因=已达到每日上限", lines[0].message)
        assertTrue(lines[3].message.contains("类型=提现营销提醒"))
        assertTrue(lines[3].message.contains("已有旧推送发送成功"))
        val highlighted = lines.filter { it.priority == Log.INFO }
        assertEquals(2, highlighted.size)
        assertTrue(highlighted[0].message.startsWith("[推送命中]"))
        assertTrue(highlighted[0].message.contains("宝箱未领取提醒"))
        assertFalse(highlighted[0].message.contains("今日已发"))
        assertTrue(highlighted[1].message.startsWith("[推送已发送]"))
        assertTrue(highlighted[1].message.contains("Reward USD 100"))
        assertTrue(highlighted[1].message.contains("sent-id"))
    }

    @Test fun noDeliveryRetainsOneSummaryWithTheBlockingReason() {
        for (event in listOf("trigger_skip", "trigger_complete")) {
            val line = requireNotNull(logger.format(event,
                listOf(source, "displayed_types" to "none", "reason" to "cooldown"), false))
            assertTrue(line.message.startsWith("[本次未发送]"))
            assertTrue(line.message.contains("仍在冷却时间内"))
            assertFalse(line.message.contains("推送已发送"))
        }
    }

    @Test fun configurationAndDeliveryFailuresRemainVisibleWithoutVerboseLogging() {
        val config = requireNotNull(logger.format("marketing_config_error", listOf("error" to "invalid regex"), false))
        val delivery = requireNotNull(logger.format("type_skip", listOf("reason" to "display_failed"), false))
        assertEquals(Log.WARN, config.priority)
        assertTrue(config.message.contains("invalid regex"))
        assertEquals(Log.WARN, delivery.priority)
        assertTrue(delivery.message.contains("系统通知展示失败"))
    }

    @Test fun verboseModeRestoresSkipsAndQuotaDetails() {
        val fields = listOf("type" to "check_in", "reason" to "daily_limit", "daily_count" to 1, "daily_limit" to 1)
        val concise = requireNotNull(logger.format("type_skip", fields, false))
        assertEquals(Log.DEBUG, concise.priority)
        assertFalse(concise.message.contains("今日已发"))
        val line = requireNotNull(logger.format("type_skip", fields, true))
        assertEquals(Log.VERBOSE, line.priority)
        assertTrue(line.message.contains("今日已发=1 每日上限=1"))
    }

    @Test fun flowSkipSummarizesAffectedTypesWithoutFrequencyDetails() {
        val line = requireNotNull(logger.format("flow_skip", listOf(
            "flow" to "main", "types" to "check_in,treasure_chest", "reason" to "cooldown",
            "remaining_seconds" to 120, "interval_seconds" to 300,
        ), false))
        assertEquals("[推送跳过] 类型=签到提醒,宝箱未领取提醒 原因=仍在冷却时间内", line.message)
    }
}
