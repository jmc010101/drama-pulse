package com.kineticafeel.shortdrama.ui.guide

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import com.kineticafeel.shortdrama.config.SpecialWithdrawUnavailableReason
import com.kineticafeel.shortdrama.config.WithdrawPayout
import com.kineticafeel.shortdrama.config.WithdrawThreshold
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.resolveSpecialWithdrawTier
import com.kineticafeel.shortdrama.data.CurrencyFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeFirstGuideTest {
    private val tier = WithdrawTier(
        id = "tier_01",
        amount = 1.0,
        threshold = WithdrawThreshold(watch = 18),
        limit = 0,
        payout = WithdrawPayout(serviceTierIndex = 0),
    )

    @Test fun clippedTitleAndEpisodesScrollIntoViewBeforeHighlighting() {
        // 首卡含两行标题与集数，底部被遮住 40px，白框还要外扩 3px。
        val scroll = homeGuideScrollDistance(cardTop = 460, cardHeight = 210, viewportHeight = 630, inset = 3)
        assertEquals(43, scroll)
        assertEquals(0, homeGuideScrollDistance(460 - scroll!!, 210, 630, 3))
    }

    @Test fun fullyVisibleCardStaysInPlaceUnlessTheBottomBarGrows() {
        assertEquals(0, homeGuideScrollDistance(460, 210, 740, 3))
        assertEquals(0, homeGuideScrollDistance(460, 210, 673, 3))
        assertEquals(1, homeGuideScrollDistance(460, 210, 672, 3))
        assertEquals(63, homeGuideScrollDistance(460, 210, 610, 3))
    }

    @Test fun guideWaitsWhenScrollingUpCannotRevealTheWholeCard() {
        assertNull(homeGuideScrollDistance(-20, 210, 630, 3))
        assertNull(homeGuideScrollDistance(120, 210, 215, 3))
        assertNull(homeGuideScrollDistance(460, 0, 630, 3))
    }

    @Test fun guideUsesRemainingEpisodesForTheCurrentTier() {
        val progress = resolveSpecialWithdrawTier(
            tiers = listOf(tier),
            supportsSpecialWithdraw = true,
            watchedEpisodes = 4,
            maxCheckInStreak = 0,
            lotteryDrawn = false,
            pendingLotteryWatchThreshold = null,
            withdrawnCents = emptySet(),
        )

        assertEquals("还差 14 集可提现 \$1", hintText(progress))
    }

    @Test fun guideUsesReadyCopyWhenTheViewingRequirementIsMet() {
        assertEquals("您可以提款", hintText(SpecialWithdrawTierResolution.Ready(tier)))
    }

    @Test fun guideWaitsForAnAvailableTier() {
        assertNull(hintText(null))
        assertNull(hintText(SpecialWithdrawTierResolution.Unavailable(
            SpecialWithdrawUnavailableReason.ALL_TIERS_WITHDRAWN,
        )))
    }

    private fun hintText(progress: SpecialWithdrawTierResolution?) = homeGuideHintText(
        progress,
        formatTierAmount = CurrencyFormatter(AppMarket.UNITED_STATES)::formatTierAmount,
        remainingMessage = { episodes, amount -> "还差 $episodes 集可提现 $amount" },
        readyMessage = { "您可以提款" },
    )
}
