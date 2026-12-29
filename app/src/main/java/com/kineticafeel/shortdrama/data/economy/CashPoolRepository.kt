package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CashPoolTaskIds
import com.kineticafeel.shortdrama.config.CashPoolTaskConfig
import com.kineticafeel.shortdrama.config.CashPrizePoolConfig
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.MoneyConfigLoader
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import net.corekit.core.log.CoreLogger

internal enum class CashPoolTask(val taskId: String) {
    WATCH_TIME(CashPoolTaskIds.WATCH_TIME),
    WATCH_EPISODES(CashPoolTaskIds.WATCH_EPISODES),
    FULL_DRAMA(CashPoolTaskIds.FULL_DRAMA),
    CHECK_IN(CashPoolTaskIds.CHECK_IN),
    RING(CashPoolTaskIds.RING_CLAIM),
    BOX(CashPoolTaskIds.BOX_CLAIM),
}

/**
 * 点击阶段领奖时保存的当期任务快照。
 *
 * @property periodId 起领时的活动期次。
 * @property task 活动任务类型。
 * @property roundId 任务轮次 ID。
 * @property coins 本轮可领的基础金币。0 表示仅领取倍率。
 * @property target 本组的计量门槛，按任务用毫秒或次数。
 */
internal data class CashPoolTaskClaim(
    val periodId: String,
    val task: CashPoolTask,
    val roundId: Long,
    val coins: Long,
    val target: Long,
) {
    val id: String get() = "cash_pool:$periodId:${task.taskId}:round:$roundId"
}

internal data class CashPoolTaskReward(val receipt: RewardReceipt?, val multiplier: BigDecimal)

/**
 * 活动任务在当前画面上的有效状态。
 *
 * @property task 活动任务类型。
 * @property progress 当前组进度，有已达标待领组时显示完整目标。
 * @property goal 每组的计量目标。观看时长用毫秒，其余用集或次。
 * @property baseCoins 当前展示的金币奖励。为空时只展示倍率。
 * @property multiplier 领取一组增加的个人瓜分权重。
 * @property claimable 当前有已达标的分组，且本人仍处于可领奖的当期。
 * @property hideCheckIn 当日的现金池签到奖励已领取。
 */
internal data class CashPoolTaskStatus(
    val task: CashPoolTask,
    val progress: Long,
    val goal: Long,
    val baseCoins: Long?,
    val multiplier: BigDecimal,
    val claimable: Boolean,
    val hideCheckIn: Boolean,
)

/**
 * 现金池页面从有效期次读取的展示和领奖状态。
 *
 * @property periodId 当前展示的期次 ID。
 * @property endsAtMillis 本期结束的 Unix 毫秒时间戳。
 * @property poolAmount 本期奖池总额，单位为市场本币。
 * @property participants 当天模拟参与人数，加上已加入本期的本人。
 * @property qualifiedEpisodes 本期累计的有效观看集数。
 * @property qualifyingEpisodes 本期取得参与资格的集数门槛。
 * @property joined 本人是否已加入该期。
 * @property multiplier 本人的瓜分权重，尚未加入时为 0。
 * @property expectedPrize 按当前进度预估的本币奖金，期满后显示已冻结的实际金额。
 * @property finalPrize 期满后冻结的可领取本币奖金。未产生可领现金时为空。
 * @property tasks 当期各阶段任务的进度。
 */
internal data class CashPoolStatus(
    val periodId: String,
    val endsAtMillis: Long,
    val poolAmount: BigDecimal,
    val participants: Int,
    val qualifiedEpisodes: Int,
    val qualifyingEpisodes: Int,
    val joined: Boolean,
    val multiplier: BigDecimal,
    val expectedPrize: BigDecimal,
    val finalPrize: BigDecimal?,
    val tasks: List<CashPoolTaskStatus>,
) {
    val qualified: Boolean get() = qualifiedEpisodes >= qualifyingEpisodes
    val canJoin: Boolean get() = qualified && !joined && finalPrize == null
    val state: String get() = when {
        finalPrize != null -> "claimable"
        joined -> "in_progress"
        else -> "not_qualified"
    }
}

internal class CashPoolRepository(
    private val dao: CashPoolDao,
    private val wallet: RewardWallet,
    private val gatedConfig: (AppMarket) -> CashPrizePoolConfig?,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val track: (String, Map<String, Any?>) -> Unit = ReelPerksAnalytics::walletEvent,
) {
    suspend fun status(market: AppMarket): CashPoolStatus? = wallet.atomic {
        val rules = gatedConfig(market) ?: return@atomic null
        val now = nowMillis()
        val current = activePeriod(market, rules, now, persist = false)
        val period = dao.pendingPrize(market.key) ?: current ?: return@atomic null
        statusOf(period, market, now)
    }

    suspend fun join(market: AppMarket, periodId: String): CashPoolStatus? {
        track("reward_action_click", mapOf("action" to "cash_prize_pool_join", "activity_period_id" to periodId))
        return wallet.atomic {
            val rules = gatedConfig(market) ?: return@atomic null
            val now = nowMillis()
            val period = activePeriod(market, rules, now, persist = false)?.takeIf { it.id == periodId }
                ?: return@atomic null
            if (period.joinedAtMillis != null || period.qualifiedEpisodes < readRules(period).qualifyingEpisodes) {
                return@atomic null
            }
            val joined = period.copy(joinedAtMillis = now)
            dao.upsertPeriod(joined)
            statusOf(joined, market, now)
        }
    }

    private suspend fun statusOf(period: CashPoolPeriodEntity, market: AppMarket, now: Long): CashPoolStatus {
        val frozen = readRules(period)
        val day = businessDay(period, now)
        val participantCount = participants(period, frozen, day)
        val poolAmount = checkNotNull(frozen.poolAmount(market.key))
        val weight = weight(period, frozen)
        val joined = period.joinedAtMillis != null
        val settled = period.finalPrize?.toBigDecimal()
        val progress = dao.tasks(period.id).associateBy { it.taskId }
        val tasks = CashPoolTask.entries.mapNotNull { task ->
            val spec = frozen.tasks[task.taskId] ?: return@mapNotNull null
            val state = progress[task.taskId]
            val today = taskDay(period.id, task, day)
            val atLimit = today.atCoinLimit(spec)
            val pending = dao.pendingRound(period.id, task.taskId, day)
            val hideCheckIn = task == CashPoolTask.CHECK_IN &&
                dao.latestRoundOnDay(period.id, task.taskId, day)?.claimedAtMillis != null
            val goal = task.goal(spec)
            val claimable = pending != null && (task != CashPoolTask.CHECK_IN || !atLimit)
            val showCoins = task == CashPoolTask.CHECK_IN || (!atLimit && pending?.coinEligible != false)
            CashPoolTaskStatus(
                task, if (pending != null) goal else state?.progress ?: 0,
                goal, spec.baseCoins.takeIf { showCoins }, spec.multiplierDelta,
                settled == null && joined && claimable, hideCheckIn,
            )
        }
        return CashPoolStatus(period.id, period.endsAtMillis, poolAmount, participantCount + if (joined) 1 else 0,
            period.qualifiedEpisodes, frozen.qualifyingEpisodes, joined, weight,
            settled ?: cashPoolPrize(poolAmount, weight, participantCount, market.currencyDecimals), settled, tasks)
    }

    suspend fun recordPlayback(market: AppMarket, dramaId: String, episodeIndex: Int, totalEpisodes: Int,
                               observation: EpisodePlaybackObservation) {
        if (episodeIndex <= 0 || dramaId.isBlank()) return
        val atMillis = observation.atMillis
        val qualified = wallet.atomic {
            val rules = gatedConfig(market) ?: return@atomic emptyList()
            val slice = observation.slice
            if (slice == null) {
                // 时长确认或结束信号可能迟于播放样本。只复核当前期已有的播放证据。
                val sampleTime = if (observation.naturalEndPositionMillis != null) atMillis - 1 else atMillis
                val period = activePeriod(market, rules, sampleTime, persist = false) ?: return@atomic emptyList()
                return@atomic listOfNotNull(recordSample(period, dramaId, episodeIndex, totalEpisodes,
                    observation, businessDay(period, sampleTime)))
            }
            if (slice.elapsedMillis <= 0) return@atomic emptyList()
            val startAt = atMillis - slice.elapsedMillis
            var sampleStart = startAt
            val unlocked = mutableListOf<Pair<String, Int>>()
            // 有效样本在活动日零点拆分，时间和跨线剧集归入各自发生的业务日期。
            while (sampleStart < atMillis) {
                val period = activePeriod(market, rules, sampleStart)
                // 在已锁定的期次起点之前也用该期时区切分，避免跨期首个样本整段落在期外。
                val zoneId = period?.zoneId ?: dao.latest(market.key)?.zoneId
                val zone = zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()
                val localDate = Instant.ofEpochMilli(sampleStart).atZone(zone).toLocalDate()
                val nextMidnight = localDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val sampleEnd = minOf(atMillis, nextMidnight, period?.endsAtMillis ?: Long.MAX_VALUE)
                if (period != null) {
                    val scoped = observation.copy(
                        slice = slice.subSlice(sampleStart - startAt, sampleEnd - startAt),
                        atMillis = sampleEnd,
                        naturalEndPositionMillis = observation.naturalEndPositionMillis.takeIf { sampleEnd == atMillis },
                    )
                    recordSample(period, dramaId, episodeIndex, totalEpisodes,
                        scoped, localDate.toEpochDay())?.let { unlocked.add(it) }
                }
                sampleStart = sampleEnd
            }
            unlocked
        }
        qualified.forEach { (periodId, episodes) ->
            CoreLogger.d("CashPool: qualified period=$periodId market=${market.key} episodes=$episodes")
            track("cash_prize_pool_qualified", mapOf("activity_period_id" to periodId))
        }
    }

    suspend fun recordAction(market: AppMarket, task: CashPoolTask, atMillis: Long, grantId: String) {
        require(task in setOf(CashPoolTask.CHECK_IN, CashPoolTask.RING, CashPoolTask.BOX))
        wallet.atomic {
            val rules = gatedConfig(market) ?: return@atomic
            val period = activePeriod(market, rules, atMillis, persist = false) ?: return@atomic
            val joinedAt = period.joinedAtMillis ?: return@atomic
            if (atMillis < joinedAt) return@atomic
            val frozen = readRules(period)
            // 基础奖励流水 ID 即活动计数的幂等键，可和普通领取共用外层事务。
            if (dao.insertAction(CashPoolActionEntity(grantId)) == -1L) return@atomic
            advanceTask(period, frozen, task, 1, businessDay(period, atMillis), atMillis)
        }
    }

    suspend fun prepareTaskClaim(market: AppMarket, task: CashPoolTask): CashPoolTaskClaim? = wallet.atomic {
        val rules = gatedConfig(market) ?: return@atomic null
        val now = nowMillis()
        val period = activePeriod(market, rules, now, persist = false) ?: return@atomic null
        if (period.joinedAtMillis == null) return@atomic null
        val frozen = readRules(period)
        val spec = frozen.tasks[task.taskId] ?: return@atomic null
        nextClaim(period.id, task, spec, taskDay(period.id, task, businessDay(period, now)))
    }

    suspend fun claimTask(market: AppMarket, claim: CashPoolTaskClaim, withAd: Boolean): CashPoolTaskReward? {
        val reward = wallet.atomic {
            val now = nowMillis()
            val rules = gatedConfig(market) ?: return@atomic null
            val period = activePeriod(market, rules, now, persist = false)?.takeIf { it.id == claim.periodId } ?: return@atomic null
            if (period.joinedAtMillis == null) return@atomic null
            val frozen = readRules(period)
            val spec = frozen.tasks[claim.task.taskId] ?: return@atomic null
            val day = businessDay(period, now)
            val today = taskDay(period.id, claim.task, day)
            // 广告返回后确认仍是同一轮、同一份奖励，过期轮次和重复点击不会入账。
            if (nextClaim(period.id, claim.task, spec, today) != claim) return@atomic null
            val credit = if (claim.coins > 0) {
                val entry = RewardEntryEntity(claim.id, "COIN", claim.coins,
                    source = SOURCE, createdAtMillis = now, market = market.key, doubleEligible = true,
                    taskId = claim.task.taskId, taskTarget = claim.target, periodId = period.id, businessDay = day)
                wallet.credit(entry) { gatedConfig(market) != null } ?: return@atomic null
            } else {
                null
            }
            if (credit != null && (spec.dailyLimit != null || claim.task == CashPoolTask.CHECK_IN)) {
                dao.upsertDailyTask(today.copy(claimedGroups = today.claimedGroups + 1))
            }
            val multiplier = spec.multiplierDelta
            dao.markRoundClaimed(claim.roundId, now)
            dao.upsertPeriod(period.copy(extraMultiplier = (period.extraMultiplier.toBigDecimal() + multiplier).toPlainString()))
            CashPoolTaskReward(credit, multiplier)
        }
        if (reward == null) {
            CoreLogger.d("CashPool: task rejected id=${claim.id} market=${market.key} withAd=$withAd")
        } else if (reward.receipt != null) {
            wallet.report(reward.receipt, withAd)
        } else {
            CoreLogger.d("CashPool: multiplier claimed id=${claim.id} market=${market.key} delta=${reward.multiplier}")
        }
        return reward
    }

    private suspend fun nextClaim(periodId: String, task: CashPoolTask, spec: CashPoolTaskConfig,
                                  today: CashPoolDailyTaskEntity): CashPoolTaskClaim? {
        val atLimit = today.atCoinLimit(spec)
        val pending = dao.pendingRound(periodId, task.taskId, today.businessDay)
        if (pending == null || (task == CashPoolTask.CHECK_IN && atLimit)) return null
        val coins = spec.baseCoins.takeIf { pending.coinEligible && !atLimit } ?: 0
        return CashPoolTaskClaim(periodId, task, pending.id, coins, task.goal(spec))
    }

    suspend fun claimPrize(market: AppMarket, periodId: String): RewardReceipt? {
        val result = wallet.atomic {
            gatedConfig(market) ?: return@atomic null
            val now = nowMillis()
            val period = dao.period(periodId)?.takeIf { it.market == market.key && it.endsAtMillis <= now && !it.claimed }
                ?: return@atomic null
            val settled = freeze(period, market.currencyDecimals)
            val bonus = settled.finalPrize?.toBigDecimal()?.takeIf { it.signum() > 0 } ?: return@atomic null
            val originalMarket = market.copy(currencyCode = settled.currency, fallbackUsdRate = settled.usdRate.toDouble())
            val entry = localCashEntry("cash_pool:$periodId:prize", SOURCE, bonus, originalMarket, now, periodId)
            val credit = wallet.credit(entry) { gatedConfig(market) != null } ?: return@atomic null
            dao.upsertPeriod(settled.copy(claimed = true))
            credit to weight(settled, readRules(settled))
        }
        if (result == null) {
            CoreLogger.d("CashPool: cash claim rejected period=$periodId market=${market.key}")
            return null
        }
        track("reward_action_click", mapOf("action" to "cash_prize_pool_claim",
            "activity_period_id" to periodId))
        wallet.report(result.first, withAd = false, poolMultiplier = result.second)
        return result.first
    }

    private suspend fun recordSample(period: CashPoolPeriodEntity, dramaId: String, episodeIndex: Int,
                                     totalEpisodes: Int, observation: EpisodePlaybackObservation,
                                     day: Long): Pair<String, Int>? {
        val rules = readRules(period)
        val atMillis = observation.atMillis
        val elapsed = observation.slice?.elapsedMillis ?: 0L
        val sampleStart = atMillis - elapsed
        val joinedAt = period.joinedAtMillis
        if (elapsed > 0 && joinedAt != null && atMillis > joinedAt) {
            val joinedElapsed = atMillis - maxOf(sampleStart, joinedAt)
            advanceTask(period, rules, CashPoolTask.WATCH_TIME, joinedElapsed, day, atMillis)
        }
        val previous = dao.episode(period.id, dramaId, episodeIndex)
            ?: if (elapsed > 0) CashPoolEpisodeEntity(period.id, dramaId, episodeIndex, "", false) else return null
        // 集数可能在首集播完后才返回。元数据更新或重播至片尾时允许重新核对整剧。
        val checkDrama = elapsed == 0L || observation.naturalEndPositionMillis != null
        if (previous.qualified && previous.contentComplete && !checkDrama) return null
        val history = EpisodeWatchEvidence.restore(previous.elapsedMillis, previous.coverage, previous.naturalEndPositionMillis)
        val priorEnd = history.confirmedEndBeforeReplay(observation)
        val evidence = history.withObservation(observation)
        val result = evidence.evaluate(observation.durationMillis)
        val newEffective = !previous.qualified && (result.effectiveWatch || priorEnd?.effectiveWatch == true)
        val newComplete = !previous.contentComplete && (result.contentComplete || priorEnd != null)
        val needed = EFFECTIVE_WATCH_MILLIS - previous.elapsedMillis
        val thresholdAt = previous.watchThresholdAtMillis ?: if (needed in 1..elapsed) sampleStart + needed else null
        val endedAt = when {
            previous.contentComplete || priorEnd != null -> previous.naturalEndAtMillis
            evidence.naturalEndPositionMillis == null -> null
            observation.naturalEndPositionMillis != null && (elapsed > 0 || previous.naturalEndPositionMillis == null) -> atMillis
            else -> previous.naturalEndAtMillis
        }
        val episode = previous.copy(
            coverage = evidence.encodeIntervals(),
            elapsedMillis = evidence.elapsedMillis,
            naturalEndPositionMillis = evidence.naturalEndPositionMillis,
            qualified = previous.qualified || newEffective,
            contentComplete = previous.contentComplete || newComplete,
            watchThresholdAtMillis = thresholdAt,
            naturalEndAtMillis = endedAt,
        )
        if (episode != previous) dao.upsertEpisode(episode)
        val next = if (newEffective) period.copy(qualifiedEpisodes = period.qualifiedEpisodes + 1) else period
        // 时长、集数只负责确认结果。任务按实际跨线的播放时间和原业务日结算。
        val qualifiedAt = if (observation.durationMillis >= EFFECTIVE_WATCH_MILLIS) thresholdAt else endedAt
        if (newEffective && joinedAt != null && qualifiedAt != null && qualifiedAt > joinedAt) {
            advanceTask(next, rules, CashPoolTask.WATCH_EPISODES, 1, businessDay(period, qualifiedAt - 1), qualifiedAt)
        }
        if (joinedAt != null && episode.contentComplete && (newComplete || checkDrama) && episodeIndex <= totalEpisodes) {
            val completedAt = dao.dramaCompletedAt(period.id, dramaId, totalEpisodes)
            if (completedAt != null && completedAt > joinedAt &&
                dao.insertAction(CashPoolActionEntity("cash_pool:${period.id}:drama:$dramaId")) != -1L) {
                advanceTask(next, rules, CashPoolTask.FULL_DRAMA, 1, businessDay(period, completedAt - 1), completedAt)
            }
        }
        if (next != period) dao.upsertPeriod(next)
        return if (period.qualifiedEpisodes < rules.qualifyingEpisodes && next.qualifiedEpisodes >= rules.qualifyingEpisodes) {
            period.id to next.qualifiedEpisodes
        } else null
    }

    private suspend fun advanceTask(period: CashPoolPeriodEntity, rules: CashPrizePoolConfig,
                                    task: CashPoolTask, amount: Long, day: Long, atMillis: Long) {
        val spec = rules.tasks[task.taskId] ?: return
        val previous = dao.task(period.id, task.taskId) ?: CashPoolTaskEntity(period.id, task.taskId)
        val today = taskDay(period.id, task, day)
        val atLimit = today.atCoinLimit(spec)
        if (task == CashPoolTask.CHECK_IN) {
            if (dao.latestRoundOnDay(period.id, task.taskId, day) != null) return
        } else {
            // 补算沿用达标日的奖励资格，但不能越过当前仍待领取的轮次。
            val pendingDay = when (task) {
                CashPoolTask.WATCH_EPISODES, CashPoolTask.FULL_DRAMA -> businessDay(period, nowMillis())
                else -> day
            }
            if (dao.pendingRound(period.id, task.taskId, pendingDay) != null) return
        }
        val lastClaim = dao.lastRoundClaimTime(period.id, task.taskId)
        val increment = when {
            lastClaim == null -> amount
            task == CashPoolTask.WATCH_TIME -> minOf(amount, (atMillis - lastClaim).coerceAtLeast(0))
            atMillis <= lastClaim -> 0
            else -> amount
        }
        if (increment == 0L) return
        val goal = task.goal(spec)
        val progress = previous.progress
        if (increment < goal - progress) {
            dao.upsertTask(previous.copy(progress = progress + increment))
            return
        }
        // 只保存一轮。达标之后到领取之前发生的行为不会结转到下一轮。
        dao.upsertTask(previous.copy(progress = 0))
        dao.insertRound(CashPoolTaskRoundEntity(periodId = period.id, taskId = task.taskId,
            businessDay = day, coinEligible = task == CashPoolTask.CHECK_IN || !atLimit))
    }

    private suspend fun activePeriod(market: AppMarket, rules: CashPrizePoolConfig, at: Long,
                                     persist: Boolean = true): CashPoolPeriodEntity? {
        // 旧期现金待领取时保留结算页，领取成功后才按当天创建当前期。
        if (dao.pendingPrize(market.key) != null) return null
        val latest = dao.latest(market.key)
        if (latest != null) {
            if (at < latest.startsAtMillis) return null
            if (at < latest.endsAtMillis) return latest.takeUnless { it.claimed }
            val frozen = freeze(latest, market.currencyDecimals)
            if (!frozen.claimed) return null
        }
        val zone = latest?.zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val window = cashPoolWindow(today, rules.startsOn, rules.periodDays, zone) ?: return null
        val period = CashPoolPeriodEntity("${market.key}:${window.startsOn}", market.key, market.currencyCode,
            market.fallbackUsdRate.toString(), window.startsOn.toEpochDay(), rules.periodDays, zone.id,
            window.startsAtMillis, window.endsAtMillis, rules.toJson())
        // 浏览活动页只预览当前规则，第一次有效播放才在交易内锁定当期规则。
        if (persist) {
            dao.upsertPeriod(period)
            CoreLogger.d("CashPool: period prepared period=${period.id} zone=$zone days=${rules.periodDays} " +
                "qualifyingEpisodes=${rules.qualifyingEpisodes} longEpisodeWatchMillis=$EFFECTIVE_WATCH_MILLIS end=${period.endsAtMillis}")
        }
        return period
    }

    private suspend fun freeze(period: CashPoolPeriodEntity, currencyDecimals: Int): CashPoolPeriodEntity {
        if (period.finalPrize != null || period.claimed) return period
        val rules = readRules(period)
        val weight = weight(period, rules)
        val lastDay = period.startsOn + period.dayCount - 1
        val prize = cashPoolPrize(checkNotNull(rules.poolAmount(period.market)), weight,
            participants(period, rules, lastDay), currencyDecimals)
        // 期末最后一天的模拟人数与实际累计权重用于结算，之后的在线参数不会改写奖金。
        val frozen = if (prize.signum() > 0) period.copy(finalPrize = prize.toPlainString()) else period.copy(claimed = true)
        dao.upsertPeriod(frozen)
        CoreLogger.d("CashPool: settlement prepared period=${period.id} multiplier=$weight prize=$prize currency=${period.currency}")
        return frozen
    }

    private fun readRules(period: CashPoolPeriodEntity): CashPrizePoolConfig =
        checkNotNull(CashPrizePoolConfig.fromJson(period.configJson))

    private fun businessDay(period: CashPoolPeriodEntity, at: Long): Long = rewardBusinessDay(at, ZoneId.of(period.zoneId))

    private suspend fun taskDay(periodId: String, task: CashPoolTask, day: Long): CashPoolDailyTaskEntity =
        dao.dailyTask(periodId, task.taskId, day) ?: CashPoolDailyTaskEntity(periodId, task.taskId, day)

    private fun CashPoolDailyTaskEntity.atCoinLimit(spec: CashPoolTaskConfig): Boolean {
        val limit = if (taskId == CashPoolTask.CHECK_IN.taskId) 1 else spec.dailyLimit
        return limit != null && claimedGroups >= limit
    }

    private fun CashPoolTask.goal(spec: CashPoolTaskConfig): Long =
        if (this == CashPoolTask.CHECK_IN) 1 else spec.groupSize

    private fun participants(period: CashPoolPeriodEntity, config: CashPrizePoolConfig, day: Long): Int {
        val dayIndex = (day - period.startsOn).coerceIn(0, period.dayCount.toLong() - 1).toInt()
        val range = config.participantRange(dayIndex)
        val random = Random(31 * period.id.hashCode() + dayIndex)
        return random.nextLong(range.first.toLong(), range.last.toLong() + 1).toInt()
    }

    private fun weight(period: CashPoolPeriodEntity, rules: CashPrizePoolConfig): BigDecimal =
        if (period.joinedAtMillis != null) rules.initialMultiplier + period.extraMultiplier.toBigDecimal()
        else BigDecimal.ZERO

    companion object {
        private const val SOURCE = "cash_prize_pool"
        @Volatile private var instance: CashPoolRepository? = null

        fun get(context: Context): CashPoolRepository = instance ?: synchronized(this) {
            instance ?: run {
                val moneyEnabled = MoneyConfigLoader.load(context.applicationContext)
                CashPoolRepository(
                    EconomyDatabase.get(context).cashPoolDao(),
                    RewardWallet.get(context),
                    gatedConfig = { market ->
                        if (!moneyEnabled || market.key != AppMarket.current().key) null
                        else CoinEconomyConfigManager.current()?.cashPool?.takeIf { it.poolAmount(market.key) != null }
                    },
                ).also { instance = it }
            }
        }
    }
}
