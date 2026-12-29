package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import com.kineticafeel.shortdrama.config.CoinBaseRewards
import com.kineticafeel.shortdrama.config.DailyTaskConfig
import com.kineticafeel.shortdrama.config.DailyTaskKind
import com.kineticafeel.shortdrama.config.DailyTasksConfigLoader
import kotlinx.coroutines.flow.Flow
import net.corekit.core.log.CoreLogger

/** 累计任务按生效档位达标，推进档位和金币入账一起提交。 */
class TaskProgressRepository internal constructor(
    private val dao: EconomyDao,
    private val wallet: RewardWallet,
    private val configs: Map<String, DailyTaskConfig>,
) {
    fun observeCounters(): Flow<List<TaskCounterEntity>> = dao.observeTaskCounters()

    /** 提交播放证据、首次达标和待发事件。返回本次是否首次内容完播。 */
    internal suspend fun recordEpisodePlayback(
        dramaId: String,
        episodeIndex: Int,
        observation: EpisodePlaybackObservation,
        marketKey: String,
        languageTag: String? = null,
        previouslyCredited: Boolean = false,
    ): Boolean = wallet.atomic {
        if (dramaId.isBlank() || episodeIndex <= 0) return@atomic false
        val previous = dao.episodeWatch(dramaId, episodeIndex) ?: EpisodeWatchEntity(dramaId, episodeIndex)
        if (previous.effectiveWatch && previous.contentComplete) return@atomic false
        val history = EpisodeWatchEvidence.restore(previous.elapsedMillis, previous.coverage, previous.naturalEndPositionMillis)
        val priorEnd = history.confirmedEndBeforeReplay(observation)
        val evidence = history.withObservation(observation)
        val result = evidence.evaluate(observation.durationMillis)
        val watch = priorEnd?.takeIf { it.effectiveWatch } ?: result
        val completion = priorEnd ?: result
        val newEffectiveWatch = watch.effectiveWatch && !previous.effectiveWatch
        val newContentComplete = completion.contentComplete && !previous.contentComplete
        val wasCounted = previous.counted || previouslyCredited
        val next = previous.copy(
            elapsedMillis = evidence.elapsedMillis,
            coverage = evidence.encodeIntervals(),
            naturalEndPositionMillis = evidence.naturalEndPositionMillis,
            counted = wasCounted || newEffectiveWatch,
            effectiveWatch = previous.effectiveWatch || newEffectiveWatch,
            contentComplete = previous.contentComplete || newContentComplete,
        )
        if (next != previous) dao.upsertEpisodeWatch(next)
        if (newEffectiveWatch && !wasCounted) bump(TASK_TOTAL_DRAMA, 1)

        suspend fun queueEvent(eventName: String, snapshot: EpisodeWatchResult, needsPayout: Boolean) {
            dao.insertPlaybackReport(PlaybackReportEntity(
                id = "$eventName:$dramaId:$episodeIndex",
                eventName = eventName,
                dramaId = dramaId,
                episodeIndex = episodeIndex,
                episodeDurationMillis = observation.durationMillis,
                watchDurationMillis = snapshot.elapsedMillis,
                coverageDurationMillis = snapshot.coveredMillis,
                naturalEnd = snapshot.naturalEnd,
                ruleVersion = 1,
                createdAtMillis = observation.atMillis,
                marketKey = marketKey,
                languageTag = languageTag,
                payoutPending = needsPayout,
            ))
        }
        if (newEffectiveWatch) queueEvent("video_effective_watch_qualified", watch, needsPayout = false)
        if (newContentComplete) queueEvent("video_play_complete", completion, needsPayout = true)
        newContentComplete
    }

    /** 仅 dev 工具：手动增加累计看剧集数，不影响播放或奖励状态。 */
    suspend fun devIncreaseEpisodesWatched(delta: Int) {
        if (delta <= 0) return
        bump(TASK_TOTAL_DRAMA, delta)
    }

    /** 仅 dev 工具：撤回累计看剧集数，不影响播放或奖励状态。 */
    suspend fun devDecreaseEpisodesWatched(delta: Int) {
        if (delta <= 0) return
        val prev = dao.getTaskCounter(TASK_TOTAL_DRAMA) ?: return
        dao.upsertTaskCounter(prev.copy(count = (prev.count - delta).coerceAtLeast(0)))
    }

    /** 累计解锁集数增加 [delta] 集（本次新解锁的集数，<=0 时忽略）。 */
    suspend fun recordEpisodesUnlocked(delta: Int) = bump(TASK_UNLOCK_DRAMA, delta)

    private suspend fun bump(taskId: String, delta: Int) = wallet.atomic {
        if (delta <= 0) return@atomic
        val prev = dao.getTaskCounter(taskId) ?: TaskCounterEntity(taskId)
        dao.upsertTaskCounter(prev.copy(count = Math.addExact(prev.count, delta)))
    }

    internal suspend fun prepareTaskReward(taskId: String, rewards: CoinBaseRewards): TaskRewardClaim? {
        val config = configs[taskId] ?: return null
        val current = dao.getTaskCounter(taskId) ?: return null
        val claim = rewards.forTask(config, current.claimedTier) ?: return null
        val eligible = current.count >= claim.target
        CoreLogger.d("Rewards: task eligibility id=${claim.id} count=${current.count} " +
            "target=${claim.target} coins=${claim.coins} eligible=$eligible")
        return claim.takeIf { eligible }
    }

    internal suspend fun claimTask(claim: TaskRewardClaim, now: Long, market: String): RewardReceipt? = wallet.atomic {
        val config = configs[claim.taskId] ?: return@atomic null
        if (config.kind != DailyTaskKind.PROGRESS && claim.tierIndex != 0) return@atomic null
        // 广告返回沿用点击时的档位目标和金币，并检查事务内进度与已领档位。
        val prev = dao.getTaskCounter(claim.taskId) ?: return@atomic null
        if (prev.claimedTier != claim.tierIndex || prev.count < claim.target) {
            CoreLogger.d("Rewards: task blocked id=${claim.id} tier=${prev.claimedTier} count=${prev.count} target=${claim.target}")
            return@atomic null
        }
        val receipt = wallet.credit(claim.entry(now, market)) ?: return@atomic null
        dao.upsertTaskCounter(prev.copy(claimedTier = claim.tierIndex + 1))
        receipt
    }

    /** Tasks 发起的授权实际成功后只保存达标进度，金币配置在用户点领取时读取。 */
    internal suspend fun markPermissionGranted(taskId: String, stillAuthorized: () -> Boolean) {
        val task = configs[taskId]?.takeIf { it.kind != DailyTaskKind.PROGRESS } ?: return
        val target = task.tiers.firstOrNull() ?: return
        val updated = wallet.atomic {
            val counter = dao.getTaskCounter(taskId) ?: TaskCounterEntity(taskId)
            if (counter.claimedTier > 0 || counter.count >= target) return@atomic false
            if (!stillAuthorized()) {
                CoreLogger.d("Rewards: permission progress blocked id=task:$taskId:0 reason=permission_not_confirmed")
                return@atomic false
            }
            dao.upsertTaskCounter(counter.copy(count = target))
            true
        }
        if (updated) {
            CoreLogger.d("Rewards: permission progress committed id=task:$taskId:0 count=$target state=claimable")
        }
    }

    companion object {
        const val TASK_TOTAL_DRAMA = "total_drama"
        const val TASK_UNLOCK_DRAMA = "unlock_drama"
        const val TASK_BOX_REWARD = "box_reward"
        const val TASK_NOTIFICATION_PERMISSION = "notification_permission"
        const val TASK_FLOATING_PERMISSION = "floating_permission"

        @Volatile
        private var instance: TaskProgressRepository? = null

        fun get(context: Context): TaskProgressRepository =
            instance ?: synchronized(this) {
                instance ?: TaskProgressRepository(
                    dao = EconomyDatabase.get(context).economyDao(),
                    wallet = RewardWallet.get(context),
                    configs = DailyTasksConfigLoader.load(context).associateBy { it.id },
                ).also { instance = it }
            }
    }
}

/**
 * 点击时生成的任务领奖快照，广告返回后复核进度并按该金额结算。
 *
 * @property taskId 包内任务配置的稳定 ID。
 * @property tierIndex 从 0 开始的本档索引，也用于构造发放幂等键。
 * @property target 本档达标量，来自 daily_tasks_config.json。
 * @property coins 本档基础金币，来自当前生效的 coin_base_reward_config。
 */
internal data class TaskRewardClaim(val taskId: String, val tierIndex: Int, val target: Int, val coins: Long) {
    val id: String get() = "task:$taskId:$tierIndex"

    fun entry(now: Long, market: String) = RewardEntryEntity(
        id = id, asset = "COIN", amount = coins, source = "daily_task", createdAtMillis = now,
        market = market, doubleEligible = true,
        taskId = if (taskId == TaskProgressRepository.TASK_NOTIFICATION_PERMISSION) "push_permission" else taskId,
        taskTarget = target.toLong(),
    )
}

/** 从任务资源取目标，从生效金币配置按索引取币额；权限任务各只有一档。 */
internal fun CoinBaseRewards.forTask(task: DailyTaskConfig, tierIndex: Int): TaskRewardClaim? {
    if (task.kind != DailyTaskKind.PROGRESS && tierIndex != 0) return null
    val target = task.tiers.getOrNull(tierIndex) ?: return null
    val coins = when (task.id) {
        TaskProgressRepository.TASK_TOTAL_DRAMA -> totalDrama.getOrNull(tierIndex)
        TaskProgressRepository.TASK_UNLOCK_DRAMA -> unlockDrama.getOrNull(tierIndex)
        TaskProgressRepository.TASK_BOX_REWARD -> boxReward.getOrNull(tierIndex)
        TaskProgressRepository.TASK_NOTIFICATION_PERMISSION -> pushPermission
        TaskProgressRepository.TASK_FLOATING_PERMISSION -> floatingPermission
        else -> null
    } ?: return null
    return TaskRewardClaim(task.id, tierIndex, target, coins)
}
