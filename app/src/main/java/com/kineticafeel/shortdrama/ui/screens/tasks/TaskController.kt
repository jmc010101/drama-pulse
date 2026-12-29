package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CoinBaseRewards
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.DailyTaskConfig
import com.kineticafeel.shortdrama.config.DailyTaskKind
import com.kineticafeel.shortdrama.config.DailyTasksConfigLoader
import com.kineticafeel.shortdrama.data.economy.TaskCounterEntity
import com.kineticafeel.shortdrama.data.economy.TaskProgressRepository
import com.kineticafeel.shortdrama.data.economy.TaskRewardClaim
import com.kineticafeel.shortdrama.data.economy.forTask
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import java.util.Locale

internal data class TaskItemUiState(
    val id: String,
    val description: String,
    val currentCount: Int,
    val target: Int,
    val rewardCoins: Long,
    val progress: Float,
    val claimable: Boolean,
    val action: TaskAction = TaskAction.CLAIM,
)

internal enum class TaskAction { CLAIM, ENABLE_NOTIFICATIONS, ENABLE_FLOATING_REMINDERS }

@Stable
internal class TaskController(
    private val configs: List<DailyTaskConfig>,
    private val progressRepo: TaskProgressRepository,
    private val rewards: CoinBaseRewards?,
    private val localeTag: String,
) {
    private var counters by mutableStateOf<Map<String, TaskCounterEntity>>(emptyMap())

    val tasks get() = configs.filter { it.kind == DailyTaskKind.PROGRESS }.mapNotNull { config ->
        val counter = counters[config.id]
        val claimedTier = counter?.claimedTier ?: 0
        val allTiersClaimed = claimedTier >= config.tiers.size
        val tier = rewards?.forTask(config, claimedTier.coerceAtMost(config.tiers.lastIndex))
            ?: return@mapNotNull null
        val target = tier.target
        val count = if (allTiersClaimed) target else (counter?.count ?: 0).coerceAtMost(target)
        val description = runCatching { String.format(Locale.forLanguageTag(localeTag), config.descTemplate(localeTag), target) }
            .getOrDefault(config.descTemplate(localeTag))
        TaskItemUiState(
            config.id,
            description,
            count,
            target,
            tier.coins,
            count.toFloat() / target,
            !allTiersClaimed && count >= target,
        )
    }

    /** 授权达标由 Room 恢复，随后使用生效配置展示可领金币。 */
    fun permissionTask(kind: DailyTaskKind, canEnable: Boolean): TaskItemUiState? {
        val config = configs.firstOrNull { it.kind == kind } ?: return null
        val counter = counters[config.id]
        if ((counter?.claimedTier ?: 0) > 0) return null
        val tier = rewards?.forTask(config, 0) ?: return null
        val count = (counter?.count ?: 0).coerceAtMost(tier.target)
        val reached = count >= tier.target
        if (!reached && !canEnable) return null
        val enableAction = when (kind) {
            DailyTaskKind.NOTIFICATION_PERMISSION -> TaskAction.ENABLE_NOTIFICATIONS
            DailyTaskKind.FLOATING_PERMISSION -> TaskAction.ENABLE_FLOATING_REMINDERS
            DailyTaskKind.PROGRESS -> return null
        }
        val action = if (reached) TaskAction.CLAIM else enableAction
        return TaskItemUiState(config.id, config.descTemplate(localeTag), count, tier.target, tier.coins,
            count.toFloat() / tier.target, true, action)
    }

    suspend fun observe() {
        progressRepo.observeCounters().collect { list -> counters = list.associateBy { it.taskId } }
    }

    suspend fun prepareClaim(taskId: String) = rewards?.let { progressRepo.prepareTaskReward(taskId, it) }
    suspend fun claim(claim: TaskRewardClaim, market: AppMarket) =
        progressRepo.claimTask(claim, System.currentTimeMillis(), market.key)
}

@Composable
internal fun rememberTaskController(): TaskController {
    val context = LocalContext.current.applicationContext
    val localeTag = LocalAppLanguage.current.contentTag
    val config by CoinEconomyConfigManager.config.collectAsState()
    val controller = remember(context, localeTag, config) {
        TaskController(DailyTasksConfigLoader.load(context), TaskProgressRepository.get(context), config?.rewards, localeTag)
    }
    LaunchedEffect(controller) { controller.observe() }
    return controller
}
