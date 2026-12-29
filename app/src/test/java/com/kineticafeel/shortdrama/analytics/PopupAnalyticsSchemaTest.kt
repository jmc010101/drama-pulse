package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.ui.screens.player.PlayerAutoClaimPopupTrigger
import com.kineticafeel.shortdrama.ui.screens.player.PlayerAutoClaimSource
import org.junit.Assert.assertEquals
import org.junit.Test

class PopupAnalyticsSchemaTest {

    @Test
    fun `reward popup enum values match tracking specification`() {
        assertEquals("close", ReelPerksAnalytics.RewardPopupTriggerMode.CLOSE)
        assertEquals("cycle_n", PlayerAutoClaimPopupTrigger.EPISODE_INTERVAL.analyticsValue)
        assertEquals("every_time", PlayerAutoClaimPopupTrigger.RING_COMPLETE.analyticsValue)
        assertEquals("user_click", PlayerAutoClaimSource.MANUAL.analyticsValue)
        assertEquals("countdown_auto", PlayerAutoClaimSource.AUTO_COUNTDOWN.analyticsValue)
    }

    @Test
    fun `exit intercept enum values match tracking specification`() {
        assertEquals("exit", ReelPerksAnalytics.ExitInterceptAction.EXIT)
        assertEquals("watch_drama", ReelPerksAnalytics.ExitInterceptAction.WATCH_DRAMA)
        assertEquals("withdraw_now", ReelPerksAnalytics.ExitInterceptAction.WITHDRAW_NOW)
        assertEquals("go_task", ReelPerksAnalytics.ExitInterceptAction.GO_TASK)
        assertEquals("claim_treasure", ReelPerksAnalytics.ExitInterceptAction.CLAIM_TREASURE)

        assertEquals("br_day1_100_unmet", ReelPerksAnalytics.ExitInterceptScene.BR_DAY1_100_UNMET)
        assertEquals("br_day1_01_unmet", ReelPerksAnalytics.ExitInterceptScene.BR_DAY1_01_UNMET)
        assertEquals("br_day1_01_met", ReelPerksAnalytics.ExitInterceptScene.BR_DAY1_01_MET)
        assertEquals(
            "br_day2plus_threshold_unmet",
            ReelPerksAnalytics.ExitInterceptScene.BR_DAY2PLUS_THRESHOLD_UNMET,
        )
        assertEquals(
            "br_day2plus_threshold_met",
            ReelPerksAnalytics.ExitInterceptScene.BR_DAY2PLUS_THRESHOLD_MET,
        )
        assertEquals(
            "non_br_checkin_unclaimed",
            ReelPerksAnalytics.ExitInterceptScene.NON_BR_CHECKIN_UNCLAIMED,
        )
        assertEquals(
            "non_br_chest_unclaimed",
            ReelPerksAnalytics.ExitInterceptScene.NON_BR_CHEST_UNCLAIMED,
        )
        assertEquals(
            "non_br_task_incomplete",
            ReelPerksAnalytics.ExitInterceptScene.NON_BR_TASK_INCOMPLETE,
        )
    }
}
