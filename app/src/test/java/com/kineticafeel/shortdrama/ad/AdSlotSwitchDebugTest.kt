package com.kineticafeel.shortdrama.ad

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.fragment.app.FragmentActivity
import com.android.common.bill.ads.AdException
import com.android.common.bill.ads.AdResult
import com.kineticafeel.shortdrama.ui.components.RewardAds
import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import kotlinx.coroutines.test.runTest
import net.corekit.core.controller.AdSlotSwitchController
import net.corekit.core.controller.ChannelUserController.UserChannelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdSlotSwitchDebugTest {

    @Test
    fun `effective switch follows remote slot result`() {
        assertTrue(resolveAdSlotAllowed(adSlotSwitchEffective = true, remoteSlotEnabled = true))
        assertFalse(resolveAdSlotAllowed(adSlotSwitchEffective = true, remoteSlotEnabled = false))
    }

    @Test
    fun `ineffective switch bypasses remote slot result`() {
        assertTrue(resolveAdSlotAllowed(adSlotSwitchEffective = false, remoteSlotEnabled = true))
        assertTrue(resolveAdSlotAllowed(adSlotSwitchEffective = false, remoteSlotEnabled = false))
    }

    @Test
    fun `coin double and exchange spin require their own exact slot in each channel`() {
        val config = """
            {
              "paid": {"RV_Normal_ADS_EARN_DOUBLE": 1, "RV_COIN_ADS_EARN_DOUBLE": 0},
              "organic": {"RV_NORMAL_ADS_EARN_DOUBLE": 1, "RV_COIN_ADS_EARN_DOUBLE": 1}
            }
        """.trimIndent()
        try {
            assertTrue(AdSlotSwitchController.updateConfig(config))
            assertTrue(AdSlotSwitchController.isEnabled(AdPositions.COIN_DOUBLE, UserChannelType.PAID))
            assertFalse(AdSlotSwitchController.isEnabled(AdPositions.EXCHANGE_SPIN, UserChannelType.PAID))
            assertFalse(AdSlotSwitchController.isEnabled(AdPositions.COIN_DOUBLE, UserChannelType.NATURAL))
            assertTrue(AdSlotSwitchController.isEnabled(AdPositions.EXCHANGE_SPIN, UserChannelType.NATURAL))
        } finally {
            AdSlotSwitchController.clearConfig()
        }
    }

    @Test
    fun `wallet rewards pass distinct positions to the SDK`() = runTest {
        withWalletAdActivity { activity ->
            val slots = listOf(
                RewardAds.doublePosition("daily_task") to "RV_Normal_ADS_EARN_DOUBLE",
                RewardAds.doublePosition("watch_ads_earn_cash") to "RV_WATCH_ADS_EARN_DOUBLE",
                AdPositions.EXCHANGE_SPIN to "RV_COIN_ADS_EARN_DOUBLE",
            )
            for ((position, expected) in slots) {
                val earned = showWalletRewarded(activity, "reward", position) { _, slot, onRewardEarned ->
                    assertEquals(expected, slot)
                    onRewardEarned()
                    AdResult.Success(Unit)
                }
                assertTrue(earned)
            }
        }
    }

    @Test
    fun `wallet rewarded ad still requires the reward callback`() = runTest {
        withWalletAdActivity { activity ->
            val earned = showWalletRewarded(activity, "exchange:spin", AdPositions.EXCHANGE_SPIN) { _, _, _ ->
                AdResult.Success(Unit)
            }

            assertFalse(earned)
        }
    }

    @Test
    fun `wallet rewarded ad cannot earn on SDK failure`() = runTest {
        withWalletAdActivity { activity ->
            val earned = showWalletRewarded(activity, "reward:double", AdPositions.COIN_DOUBLE) { _, _, onRewardEarned ->
                onRewardEarned()
                AdResult.Failure(AdException(1002, "No fill"))
            }
            assertFalse(earned)
        }
    }

    private suspend fun withWalletAdActivity(test: suspend (FragmentActivity) -> Unit) {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread() = true
        })
        try {
            val prefs = FakeSharedPreferences()
            val activity = object : FragmentActivity() {
                override fun getApplicationContext() = this

                override fun getSharedPreferences(name: String, mode: Int) = prefs
            }

            InterstitialAdDebugSwitches.setAdSlotSwitchEffective(activity, false)
            test(activity)
        } finally {
            ArchTaskExecutor.getInstance().setDelegate(null)
        }
    }
}
