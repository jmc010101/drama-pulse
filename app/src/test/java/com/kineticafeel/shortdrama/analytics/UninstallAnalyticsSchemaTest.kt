package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.ui.uninstall.UninstallBranch
import org.junit.Assert.assertEquals
import org.junit.Test

class UninstallAnalyticsSchemaTest {

    @Test
    fun `uninstall event names match tracking specification`() {
        assertEquals("uninstall_shortcut_click", ReelPerksAnalytics.UninstallEvent.SHORTCUT_CLICK)
        assertEquals("uninstall_retain_btn_click", ReelPerksAnalytics.UninstallEvent.RETAIN_BUTTON_CLICK)
        assertEquals("uninstall_retain_logic_show", ReelPerksAnalytics.UninstallEvent.RETAIN_LOGIC_SHOW)
        assertEquals("uninstall_reason_btn_click", ReelPerksAnalytics.UninstallEvent.REASON_BUTTON_CLICK)
        assertEquals("click_btn", ReelPerksAnalytics.UninstallProperty.CLICK_BUTTON)
        assertEquals("logic_type", ReelPerksAnalytics.UninstallProperty.LOGIC_TYPE)
    }

    @Test
    fun `uninstall property values distinguish buttons and retain logic`() {
        assertEquals("btn_withdraw", ReelPerksAnalytics.UninstallRetainButton.WITHDRAW_NOW)
        assertEquals("btn_uninstall", ReelPerksAnalytics.UninstallRetainButton.UNINSTALL_ANYWAY)
        assertEquals("gift_300_usd", UninstallBranch.PRIVILEGE.wire)
        assertEquals("normal_gap", UninstallBranch.EPISODE_GAP.wire)
        assertEquals("btn_confirm_uninstall", ReelPerksAnalytics.UninstallReasonButton.CONTINUE_UNINSTALL)
        assertEquals("btn_keep", ReelPerksAnalytics.UninstallReasonButton.KEEP_APP)
    }
}
