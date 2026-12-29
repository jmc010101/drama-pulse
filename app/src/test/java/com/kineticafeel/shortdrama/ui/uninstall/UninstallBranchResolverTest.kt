package com.kineticafeel.shortdrama.ui.uninstall

import com.kineticafeel.shortdrama.config.WithdrawThreshold
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.WithdrawWatchActivationPolicy
import com.kineticafeel.shortdrama.config.WithdrawWatchActivationStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UninstallBranchResolverTest {
    @Test
    fun `paid users below threshold receive privilege in every region`() {
        assertEquals(
            UninstallBranch.PRIVILEGE,
            resolveUninstallBranch(
                isPaidUser = true,
                supportsSpecialWithdraw = false,
                watchedEpisodes = 2,
                privilegeThreshold = 3,
            ),
        )
    }

    @Test
    fun `paid Brazil users at threshold receive episode gap offer`() {
        assertEquals(
            UninstallBranch.EPISODE_GAP,
            resolveUninstallBranch(
                isPaidUser = true,
                supportsSpecialWithdraw = true,
                watchedEpisodes = 3,
                privilegeThreshold = 3,
            ),
        )
    }

    @Test
    fun `paid non Brazil users at threshold still receive privilege`() {
        assertEquals(
            UninstallBranch.PRIVILEGE,
            resolveUninstallBranch(
                isPaidUser = true,
                supportsSpecialWithdraw = false,
                watchedEpisodes = 3,
                privilegeThreshold = 3,
            ),
        )
    }

    @Test
    fun `non paid users do not receive an uninstall offer`() {
        assertNull(
            resolveUninstallBranch(
                isPaidUser = false,
                supportsSpecialWithdraw = true,
                watchedEpisodes = 0,
                privilegeThreshold = 3,
            ),
        )
    }

    @Test
    fun `300 tier with activation policy is selected for privilege trigger`() {
        val tier = WithdrawTier(
            id = "tier_04",
            amount = 300.0,
            threshold = WithdrawThreshold(
                watch = 0,
                watchActivationPolicy = WithdrawWatchActivationPolicy(
                    steps = listOf(WithdrawWatchActivationStep(day = 1, watch = 20)),
                ),
            ),
            limit = 0,
        )

        assertEquals(tier, findPrivilegeWatchActivationTier(listOf(tier)))
        var activatedTierId: String? = null
        assertTrue(activatePrivilegeWatchPolicy(listOf(tier)) { activatedTierId = it })
        assertEquals("tier_04", activatedTierId)
    }

    @Test
    fun `old online 300 tier without activation policy is a safe no-op`() {
        val legacyTier = WithdrawTier(
            id = "tier_04",
            amount = 300.0,
            threshold = WithdrawThreshold(watch = 0),
            limit = 0,
        )

        assertNull(findPrivilegeWatchActivationTier(listOf(legacyTier)))
        assertFalse(activatePrivilegeWatchPolicy(listOf(legacyTier)) { error("must not activate") })
    }

}
