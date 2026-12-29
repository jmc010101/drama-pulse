package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecialWithdrawTierResolverTest {
    @Test
    fun oneTimeTierRemainsEligibleAfterLocalRecordButIsSkippedAfterApiAcceptance() {
        val extra = tier("br_extra_01", 0.02, 6).copy(
            payout = WithdrawPayout(serviceTierIndex = 2, lifetimeApiLimit = 1),
        )
        val regular = tier("tier_01", 0.1, 8)
        fun resolveWithCount(count: Int) = resolveSpecialWithdrawTier(
            tiers = listOf(extra, regular), supportsSpecialWithdraw = true,
            watchedEpisodes = 0, maxCheckInStreak = 0, lotteryDrawn = false,
            pendingLotteryWatchThreshold = null, withdrawnCents = setOf(2L),
            realPayoutCountsByTierId = mapOf(extra.id to count),
        )
        assertPending(extra, 6, resolveWithCount(0))
        assertPending(regular, 8, resolveWithCount(1))
    }

    @Test
    fun progressesAcrossRemoteSpecialTiersByWatchRequirement() {
        val low = tier("low", amount = 0.1, watch = 8)
        val high = tier("high", amount = 0.3, watch = 18)
        val remote = tier("remote", amount = 0.5, watch = 30)
        val tiers = listOf(remote, low, high)

        assertPending(low, remaining = 1, resolve(tiers, watched = 7))
        assertPending(high, remaining = 10, resolve(tiers, watched = 8))
        assertPending(remote, remaining = 12, resolve(tiers, watched = 18))

        val ready = resolve(tiers, watched = 30)
        assertEquals(remote, (ready as SpecialWithdrawTierResolution.Ready).tier)
    }

    @Test
    fun onlyIncludesLotteryTierAfterActivation() {
        val low = tier("low", amount = 0.1, watch = 8)
        val high = tier("high", amount = 0.3, watch = 18, lotteryGated = true)

        val beforeDraw = resolve(listOf(low, high), watched = 8, lotteryDrawn = false)
        assertEquals(low, (beforeDraw as SpecialWithdrawTierResolution.Ready).tier)

        assertPending(
            high,
            remaining = 10,
            resolve(listOf(low, high), watched = 8, lotteryDrawn = true),
        )
    }

    @Test
    fun skipsWithdrawnTierAndUsesResetProgressForNextTier() {
        val low = tier("low", amount = 0.1, watch = 8)
        val high = tier("high", amount = 0.3, watch = 18)

        assertPending(
            high,
            remaining = 18,
            resolve(listOf(low, high), watched = 0, withdrawnCents = setOf(10L)),
        )
    }

    @Test
    fun withdrawnTierStaysIgnoredAndDoesNotChangeNextTierThreshold() {
        val low = tier("low", amount = 0.1, watch = 8).copy(
            threshold = WithdrawThreshold(
                watch = 8,
                watchByPayoutNumber = listOf(WithdrawWatchStep(payoutNumber = 2, watch = 10)),
            ),
        )
        val high = tier("high", amount = 0.3, watch = 18).copy(
            threshold = WithdrawThreshold(
                watch = 18,
                watchByPayoutNumber = listOf(WithdrawWatchStep(payoutNumber = 2, watch = 20)),
            ),
        )

        assertPending(
            high,
            remaining = 18,
            resolveSpecialWithdrawTier(
                tiers = listOf(low, high),
                supportsSpecialWithdraw = true,
                watchedEpisodes = 0,
                maxCheckInStreak = 0,
                lotteryDrawn = false,
                pendingLotteryWatchThreshold = null,
                withdrawnCents = setOf(10L),
                realPayoutCountsByTierId = mapOf(low.id to 1),
            ),
        )
    }

    @Test
    fun unwithdrawnTierUsesEffectiveThresholdForReminder() {
        val low = tier("low", amount = 0.1, watch = 8).copy(
            threshold = WithdrawThreshold(
                watch = 8,
                watchByPayoutNumber = listOf(WithdrawWatchStep(payoutNumber = 2, watch = 10)),
            ),
        )

        val result = resolveSpecialWithdrawTier(
            tiers = listOf(low),
            supportsSpecialWithdraw = true,
            watchedEpisodes = 8,
            maxCheckInStreak = 0,
            lotteryDrawn = false,
            pendingLotteryWatchThreshold = null,
            withdrawnCents = emptySet(),
            realPayoutCountsByTierId = mapOf(low.id to 1),
        )

        assertPending(low.copy(threshold = low.threshold.copy(watch = 10)), remaining = 2, result)
    }

    @Test
    fun zeroNextWatchThresholdCompletesLotteryTierAndAdvancesRight() {
        val high = tier("high", amount = 0.3, watch = 18, lotteryGated = true)
        val remote = tier("remote", amount = 0.5, watch = 30)

        assertPending(
            remote,
            remaining = 22,
            resolve(
                listOf(high, remote),
                watched = 8,
                lotteryDrawn = true,
                pendingLotteryWatchThreshold = 0,
            ),
        )
    }

    @Test
    fun nextWatchThresholdOverridesPayoutNumberThresholdOnce() {
        val high = tier("high", amount = 0.3, watch = 18, lotteryGated = true).copy(
            threshold = WithdrawThreshold(
                watch = 18,
                watchByPayoutNumber = listOf(WithdrawWatchStep(payoutNumber = 2, watch = 20)),
            ),
        )

        val result = resolveSpecialWithdrawTier(
            tiers = listOf(high),
            supportsSpecialWithdraw = true,
            watchedEpisodes = 3,
            maxCheckInStreak = 0,
            lotteryDrawn = true,
            pendingLotteryWatchThreshold = 5,
            withdrawnCents = emptySet(),
            realPayoutCountsByTierId = mapOf(high.id to 1),
        )

        assertPending(high.copy(threshold = high.threshold.copy(watch = 5)), remaining = 2, result)
    }

    @Test
    fun reportsAllConfiguredTiersWithdrawn() {
        val result = resolve(
            listOf(tier("low", amount = 0.1, watch = 8)),
            watched = 0,
            withdrawnCents = setOf(10L),
        )

        assertEquals(
            SpecialWithdrawUnavailableReason.ALL_TIERS_WITHDRAWN,
            (result as SpecialWithdrawTierResolution.Unavailable).reason,
        )
    }

    @Test
    fun appliesRevealAndUnlockCheckInBeforeSelectingTier() {
        val revealedLater = tier(
            id = "later",
            amount = 0.5,
            watch = 30,
            revealCheckIn = 2,
            unlockCheckIn = 3,
        )

        assertUnavailable(
            SpecialWithdrawUnavailableReason.REVEAL_CHECK_IN_NOT_MET,
            resolve(listOf(revealedLater), watched = 0, maxCheckInStreak = 1),
        )
        assertUnavailable(
            SpecialWithdrawUnavailableReason.UNLOCK_CHECK_IN_NOT_MET,
            resolve(listOf(revealedLater), watched = 0, maxCheckInStreak = 2),
        )
        assertPending(
            revealedLater,
            remaining = 30,
            resolve(listOf(revealedLater), watched = 0, maxCheckInStreak = 3),
        )
    }

    @Test
    fun appliesVisibleTierHideRules() {
        val low = tier("low", amount = 0.1, watch = 8)
        val hider = WithdrawTier(
            id = "hider",
            amount = 100.0,
            threshold = WithdrawThreshold(watch = 0),
            limit = 0,
            lottery = WithdrawLottery(hidesTiers = listOf(low.id)),
        )

        assertUnavailable(
            SpecialWithdrawUnavailableReason.ALL_HIDDEN,
            resolve(listOf(low, hider), watched = 0),
        )
    }

    private fun resolve(
        tiers: List<WithdrawTier>,
        watched: Int,
        lotteryDrawn: Boolean = false,
        pendingLotteryWatchThreshold: Int? = null,
        withdrawnCents: Set<Long> = emptySet(),
        maxCheckInStreak: Int = 0,
    ) = resolveSpecialWithdrawTier(
        tiers = tiers,
        supportsSpecialWithdraw = true,
        watchedEpisodes = watched,
        maxCheckInStreak = maxCheckInStreak,
        lotteryDrawn = lotteryDrawn,
        pendingLotteryWatchThreshold = pendingLotteryWatchThreshold,
        withdrawnCents = withdrawnCents,
    )

    private fun assertPending(
        tier: WithdrawTier,
        remaining: Int,
        result: SpecialWithdrawTierResolution,
    ) {
        assertTrue(result is SpecialWithdrawTierResolution.Pending)
        result as SpecialWithdrawTierResolution.Pending
        assertEquals(tier, result.tier)
        assertEquals(remaining, result.remainingEpisodes)
    }

    private fun assertUnavailable(
        reason: SpecialWithdrawUnavailableReason,
        result: SpecialWithdrawTierResolution,
    ) {
        assertTrue(result is SpecialWithdrawTierResolution.Unavailable)
        assertEquals(reason, (result as SpecialWithdrawTierResolution.Unavailable).reason)
    }

    private fun tier(
        id: String,
        amount: Double,
        watch: Int,
        lotteryGated: Boolean = false,
        revealCheckIn: Int = 0,
        unlockCheckIn: Int = 0,
    ) = WithdrawTier(
        id = id,
        amount = amount,
        threshold = WithdrawThreshold(
            watch = watch,
            revealCheckIn = revealCheckIn,
            unlockCheckIn = unlockCheckIn,
        ),
        limit = 0,
        payout = WithdrawPayout(serviceTierIndex = 0),
        lottery = WithdrawLottery(gated = lotteryGated),
    )
}
