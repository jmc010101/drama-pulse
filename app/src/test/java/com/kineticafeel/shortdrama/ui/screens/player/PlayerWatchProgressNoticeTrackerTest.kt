package com.kineticafeel.shortdrama.ui.screens.player

import com.kineticafeel.shortdrama.config.WithdrawLottery
import com.kineticafeel.shortdrama.config.WithdrawPayout
import com.kineticafeel.shortdrama.config.WithdrawThreshold
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.resolveSpecialWithdrawTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerWatchProgressNoticeTrackerTest {
    private val tracker = PlayerWatchProgressNoticeTracker()
    private val low = tier("low", 0.1, 5)
    private val high = tier("high", 0.3, 15)

    @Test
    fun `initial load and duplicate database emissions are silent`() {
        assertNull(update(2))
        assertNull(update(2))
        assertEquals(PlayerWatchProgressNotice.Progress(1, 2), update(3))
        assertNull(update(3))
    }

    @Test
    fun `completing the target wins over progressing to the next tier`() {
        assertNull(update(4, tiers = listOf(low, high)))
        assertEquals(PlayerWatchProgressNotice.Complete, update(5, tiers = listOf(low, high)))
        assertNull(update(5, tiers = listOf(low, high)))
        assertEquals(PlayerWatchProgressNotice.Progress(1, 9), update(6, tiers = listOf(low, high)))
    }

    @Test
    fun `completed requirements never produce another progress or completion toast`() {
        update(4)
        assertEquals(PlayerWatchProgressNotice.Complete, update(5))
        assertNull(update(6))
        assertNull(update(7))
        val reopened = PlayerWatchProgressNoticeTracker()
        assertNull(reopened.onProgress(7, 0) { error("Initial state must not trigger resolution") })
    }

    @Test
    fun `batched growth uses the actual delta and crossing a threshold completes once`() {
        update(0)
        assertEquals(PlayerWatchProgressNotice.Progress(3, 2), update(3))
        assertEquals(PlayerWatchProgressNotice.Complete, update(8))
        assertNull(update(9))
    }

    @Test
    fun `withdrawal baseline resets are silent and subsequent progress uses the new cycle`() {
        update(4)
        assertEquals(PlayerWatchProgressNotice.Complete, update(5))
        assertNull(update(5, baseline = 5, tiers = listOf(high)))
        assertEquals(PlayerWatchProgressNotice.Progress(1, 14), update(6, baseline = 5, tiers = listOf(high)))
        assertNull(update(6, baseline = 0, tiers = listOf(high)))
    }

    @Test
    fun `counter decreases are not progress`() {
        update(4)
        assertNull(update(3))
        assertNull(update(3))
    }

    @Test
    fun `configuration updates alone never produce completion`() {
        update(3)
        val lowered = low.copy(threshold = WithdrawThreshold(watch = 3))
        assertNull(update(3, tiers = listOf(lowered)))
        assertNull(update(4, tiers = listOf(lowered)))
    }

    @Test
    fun `unsupported market and unavailable data remain silent`() {
        update(2)
        assertNull(update(3, supported = false))
        assertNull(tracker.onProgress(4, 0) { null })
    }

    @Test
    fun `locked unactivated and withdrawn tiers do not trigger notices`() {
        update(2)
        assertNull(update(3, tiers = listOf(low.copy(threshold = WithdrawThreshold(watch = 5, unlockCheckIn = 2)))))
        assertNull(update(4, tiers = listOf(low.copy(lottery = WithdrawLottery(gated = true)))))
        assertNull(update(5, withdrawnCents = setOf(10L)))
    }

    @Test
    fun `lottery threshold override determines remaining episodes and completion`() {
        val lottery = high.copy(lottery = WithdrawLottery(gated = true))
        update(2, tiers = listOf(lottery), lotteryDrawn = true, override = 4)
        assertEquals(
            PlayerWatchProgressNotice.Progress(1, 1),
            update(3, tiers = listOf(lottery), lotteryDrawn = true, override = 4),
        )
        assertEquals(
            PlayerWatchProgressNotice.Complete,
            update(4, tiers = listOf(lottery), lotteryDrawn = true, override = 4),
        )
        assertNull(update(5, tiers = listOf(lottery), lotteryDrawn = true, override = 0))
    }

    private fun update(
        total: Int,
        baseline: Int = 0,
        tiers: List<WithdrawTier> = listOf(low),
        supported: Boolean = true,
        lotteryDrawn: Boolean = false,
        override: Int? = null,
        withdrawnCents: Set<Long> = emptySet(),
    ) = tracker.onProgress(total, baseline) { watched ->
        resolveSpecialWithdrawTier(
            tiers = tiers,
            supportsSpecialWithdraw = supported,
            watchedEpisodes = watched,
            maxCheckInStreak = 0,
            lotteryDrawn = lotteryDrawn,
            pendingLotteryWatchThreshold = override,
            withdrawnCents = withdrawnCents,
        )
    }

    private fun tier(id: String, amount: Double, watch: Int) = WithdrawTier(
        id = id,
        amount = amount,
        threshold = WithdrawThreshold(watch = watch),
        limit = 0,
        payout = WithdrawPayout(serviceTierIndex = 0),
    )
}
