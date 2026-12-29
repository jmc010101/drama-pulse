package com.kineticafeel.shortdrama.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CoinEconomyConfig
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.data.economy.ChestClaimState
import com.kineticafeel.shortdrama.data.economy.RewardCenter
import com.kineticafeel.shortdrama.data.economy.RewardReceipt
import com.kineticafeel.shortdrama.data.economy.rewardBusinessDay
import kotlinx.coroutines.delay

data class HomeTreasureChestState(
    val remainingDraws: Int,
    val remainingSeconds: Int,
    val isReady: Boolean,
) {
    val isVisible: Boolean get() = remainingDraws > 0
}

internal fun ChestClaimState.toUiState(dailyLimit: Int, now: Long): HomeTreasureChestState {
    val remaining = (dailyLimit - claimed).coerceAtLeast(0)
    val left = (readyAtMillis - now).coerceAtLeast(0)
    return HomeTreasureChestState(remaining, ((left + 999) / 1000).toInt(), remaining > 0 && left == 0L)
}

@Stable
class HomeTreasureChestController internal constructor(private val rewards: RewardCenter) {
    var state by mutableStateOf(HomeTreasureChestState(0, 0, false))
        private set

    private var snapshot: ChestClaimState? = null

    internal suspend fun refresh(config: CoinEconomyConfig) {
        val now = System.currentTimeMillis()
        val next = rewards.chestState(rewardBusinessDay(now), now, config.chestCooldownMillis)
        snapshot = next
        state = next.toUiState(config.chestDailyLimit, now)
    }

    internal suspend fun grantReward(expected: ChestClaimState, config: CoinEconomyConfig, market: AppMarket): RewardReceipt? {
        val result = rewards.grantBox(expected, config.chestDailyLimit, config.chestCooldownMillis,
            config.rewards.box, System.currentTimeMillis(), market)
        refresh(CoinEconomyConfigManager.current() ?: config)
        return result
    }

    internal fun readyOpportunity(): ChestClaimState? = snapshot?.takeIf { state.isReady }
}

@Composable
fun rememberHomeTreasureChestController(): HomeTreasureChestController {
    val context = LocalContext.current.applicationContext
    val config by CoinEconomyConfigManager.config.collectAsState()
    val controller = remember(context) { HomeTreasureChestController(RewardCenter.get(context)) }
    LaunchedEffect(controller, config) {
        val current = config ?: return@LaunchedEffect
        while (true) {
            controller.refresh(current)
            delay(1000)
        }
    }
    return controller
}

val LocalHomeTreasureChestController = staticCompositionLocalOf<HomeTreasureChestController?> { null }
