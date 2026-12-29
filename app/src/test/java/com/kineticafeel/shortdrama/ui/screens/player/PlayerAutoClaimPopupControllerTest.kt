package com.kineticafeel.shortdrama.ui.screens.player

import com.kineticafeel.shortdrama.config.PlayerAutoClaimPopupConfig
import com.kineticafeel.shortdrama.config.PlayerAutoClaimPopupMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerAutoClaimPopupControllerTest {

    @Test
    fun `default mode never opens a popup`() {
        val controller = PlayerAutoClaimPopupController().apply { enabled = true }
        var noPopupReports = 0

        repeat(5) {
            controller.onEpisodeCompleted()
        }
        assertFalse(
            controller.onRingCompleted(roundKey = 0) {
                noPopupReports++
            },
        )
        assertFalse(
            controller.onRingCompleted(roundKey = 0) {
                noPopupReports++
            },
        )
        assertEquals(1, noPopupReports)
        assertNull(controller.pendingTrigger)
    }

    @Test
    fun `episode interval counts episodes independently and checks only when ring completes`() {
        val controller = PlayerAutoClaimPopupController(
            PlayerAutoClaimPopupConfig(PlayerAutoClaimPopupMode.EPISODE_INTERVAL, 2),
        ).apply { enabled = true }

        controller.onEpisodeCompleted()
        assertEquals(1, controller.unclaimedEpisodeCount)
        assertFalse(controller.onRingCompleted(roundKey = 0))

        // 本轮已经在集数不足时处理过满环；之后完成剧集不补弹。
        controller.onEpisodeCompleted()
        assertEquals(2, controller.unclaimedEpisodeCount)
        assertNull(controller.pendingTrigger)
        assertFalse(controller.onRingCompleted(roundKey = 0))

        // 手动领取开启新一轮；已满足的 2 集在弹框触发时被消费。
        controller.onClaimCompleted()
        assertEquals(2, controller.unclaimedEpisodeCount)
        assertTrue(controller.onRingCompleted(roundKey = 1))
        assertEquals(PlayerAutoClaimPopupTrigger.EPISODE_INTERVAL, controller.pendingTrigger)
        assertEquals(2, controller.unclaimedEpisodeCount)

        // 没有再完成 2 集时，后续满环不重复弹。
        controller.onClaimCompleted()
        assertEquals(0, controller.unclaimedEpisodeCount)
        assertFalse(controller.onRingCompleted(roundKey = 2))
        assertNull(controller.pendingTrigger)

        controller.onEpisodeCompleted()
        controller.onEpisodeCompleted()
        assertTrue(controller.onRingCompleted(roundKey = 3))
        assertEquals(PlayerAutoClaimPopupTrigger.EPISODE_INTERVAL, controller.pendingTrigger)
    }

    @Test
    fun `episode interval one does not trigger when ring fills before current episode ends`() {
        val controller = PlayerAutoClaimPopupController(
            PlayerAutoClaimPopupConfig(PlayerAutoClaimPopupMode.EPISODE_INTERVAL, 1),
        ).apply { enabled = true }

        assertFalse(controller.onRingCompleted(roundKey = 0))
        controller.onEpisodeCompleted()

        assertEquals(1, controller.unclaimedEpisodeCount)
        assertNull(controller.pendingTrigger)
        assertFalse(controller.onRingCompleted(roundKey = 0))

        controller.onClaimCompleted()
        assertEquals(1, controller.unclaimedEpisodeCount)
        assertTrue(controller.onRingCompleted(roundKey = 1))
        assertEquals(PlayerAutoClaimPopupTrigger.EPISODE_INTERVAL, controller.pendingTrigger)

        controller.onClaimCompleted()
        assertEquals(0, controller.unclaimedEpisodeCount)
        assertFalse(controller.onRingCompleted(roundKey = 2))

        controller.onEpisodeCompleted()
        assertTrue(controller.onRingCompleted(roundKey = 3))
        assertEquals(PlayerAutoClaimPopupTrigger.EPISODE_INTERVAL, controller.pendingTrigger)
    }

    @Test
    fun `episode interval consumes one interval and keeps surplus episodes`() {
        val controller = PlayerAutoClaimPopupController(
            PlayerAutoClaimPopupConfig(PlayerAutoClaimPopupMode.EPISODE_INTERVAL, 2),
        ).apply { enabled = true }

        repeat(3) { controller.onEpisodeCompleted() }
        assertTrue(controller.onRingCompleted(roundKey = 0))
        // 曝光期间保留触发时的完整快照供埋点使用。
        assertEquals(3, controller.unclaimedEpisodeCount)

        controller.onClaimCompleted()
        // 触发消费 2 集，超出的 1 集继续用于下一间隔。
        assertEquals(1, controller.unclaimedEpisodeCount)
        assertFalse(controller.onRingCompleted(roundKey = 1))

        controller.onEpisodeCompleted()
        assertTrue(controller.onRingCompleted(roundKey = 2))
    }

    @Test
    fun `ring mode handles each round only once`() {
        val controller = PlayerAutoClaimPopupController(
            PlayerAutoClaimPopupConfig(PlayerAutoClaimPopupMode.RING_COMPLETE, 2),
        ).apply { enabled = true }

        assertTrue(controller.onRingCompleted(roundKey = 4))
        assertEquals(PlayerAutoClaimPopupTrigger.RING_COMPLETE, controller.pendingTrigger)

        controller.dismiss()
        assertFalse(controller.onRingCompleted(roundKey = 4))
        assertTrue(controller.onRingCompleted(roundKey = 5))
    }

    @Test
    fun `disabled controller ignores triggers and disabling closes an open popup`() {
        val controller = PlayerAutoClaimPopupController(
            PlayerAutoClaimPopupConfig(PlayerAutoClaimPopupMode.RING_COMPLETE, 2),
        )

        assertFalse(controller.onRingCompleted(roundKey = 0))
        controller.enabled = true
        assertTrue(controller.onRingCompleted(roundKey = 0))
        controller.enabled = false
        assertNull(controller.pendingTrigger)
    }
}
