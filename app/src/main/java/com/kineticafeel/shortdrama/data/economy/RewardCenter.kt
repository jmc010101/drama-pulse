package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.economy.TaskProgressRepository.Companion.TASK_BOX_REWARD
import kotlinx.coroutines.flow.map
import net.corekit.core.log.CoreLogger

/** 宝箱、圆环和欢迎奖励，进度消耗与到账在同一事务内完成。 */
internal class RewardCenter private constructor(
    private val dao: EconomyDao,
    private val wallet: RewardWallet,
    private val cashPool: CashPoolRepository,
) {
    val ring = dao.observeWatchRing().map { it ?: WatchRingState() }

    suspend fun welcomeAvailable(): Boolean = wallet.getEntry(WELCOME_ID) == null

    suspend fun grantWelcome(amount: Long, now: Long, market: AppMarket): RewardReceipt? =
        wallet.credit(coinEntry(WELCOME_ID, amount, "new_user", now, market))

    suspend fun addRingProgress(elapsedMillis: Long, durationMillis: Long) = wallet.atomic {
        if (elapsedMillis <= 0 || durationMillis <= 0) return@atomic
        val previous = dao.watchRing() ?: WatchRingState()
        if (previous.elapsedMillis < durationMillis) {
            val next = (previous.elapsedMillis + elapsedMillis).coerceAtMost(durationMillis)
            dao.upsertWatchRing(previous.copy(elapsedMillis = next))
            if (next == durationMillis) {
                CoreLogger.d("Rewards: ring ready prepared id=ring:${previous.round} elapsedMs=$next durationMs=$durationMillis")
            }
        }
    }

    suspend fun grantRing(round: Long, amount: Long, durationMillis: Long, now: Long, market: AppMarket): RewardReceipt? =
        wallet.atomic {
            val id = "ring:$round"
            val previous = dao.watchRing() ?: return@atomic null
            // 用点击时的有效时长和金币。插屏返回后复核轮次，以免同一进度重复入账。
            val eligible = previous.round == round && previous.elapsedMillis >= durationMillis
            CoreLogger.d("Rewards: ring eligibility id=$id currentRound=${previous.round} elapsedMs=${previous.elapsedMillis} " +
                "durationMs=$durationMillis coins=$amount eligible=$eligible")
            if (!eligible) return@atomic null
            val receipt = wallet.credit(coinEntry(id, amount, "drama_ring", now, market)) ?: return@atomic null
            dao.upsertWatchRing(previous.copy(round = round + 1, elapsedMillis = 0))
            cashPool.recordAction(market, CashPoolTask.RING, now, receipt.entry.id)
            receipt
        }

    suspend fun chestState(day: Long, now: Long, cooldown: Long): ChestClaimState = wallet.atomic {
        dao.chestState(day) ?: ChestClaimState(day, 0, Math.addExact(now, cooldown)).also {
            dao.upsertChestState(it)
            CoreLogger.d("Rewards: chest day prepared id=box:$day:0 cooldownMs=$cooldown readyAt=${it.readyAtMillis}")
        }
    }

    suspend fun grantBox(expected: ChestClaimState, limit: Int, cooldown: Long, amount: Long,
                         now: Long, market: AppMarket): RewardReceipt? = wallet.atomic {
        val day = rewardBusinessDay(now)
        val id = "box:${expected.businessDay}:${expected.claimed}"
        val actual = dao.chestState(day)
        // 实际广告展示后，仍须满足原机会、当天剩余次数和冷却。余额与宝箱次数同步推进。
        val eligible = actual == expected && actual.claimed < limit && now >= actual.readyAtMillis
        CoreLogger.d("Rewards: chest eligibility id=$id day=$day claimed=${actual?.claimed} limit=$limit " +
            "readyAt=${actual?.readyAtMillis} cooldownMs=$cooldown coins=$amount eligible=$eligible")
        if (!eligible || actual == null) return@atomic null
        val receipt = wallet.credit(coinEntry(id, amount, "treasure_chest", now, market, day))
            ?: return@atomic null
        dao.upsertChestState(actual.copy(claimed = actual.claimed + 1, readyAtMillis = Math.addExact(now, cooldown)))
        val counter = dao.getTaskCounter(TASK_BOX_REWARD) ?: TaskCounterEntity(TASK_BOX_REWARD)
        dao.upsertTaskCounter(counter.copy(count = Math.addExact(counter.count, 1)))
        cashPool.recordAction(market, CashPoolTask.BOX, now, receipt.entry.id)
        receipt
    }

    companion object {
        private const val WELCOME_ID = "welcome"
        @Volatile private var instance: RewardCenter? = null

        fun get(context: Context): RewardCenter = instance ?: synchronized(this) {
            instance ?: RewardCenter(
                EconomyDatabase.get(context).economyDao(),
                RewardWallet.get(context),
                CashPoolRepository.get(context),
            ).also { instance = it }
        }
    }
}

internal fun coinEntry(id: String, amount: Long, source: String, now: Long, market: AppMarket,
                       day: Long? = null) = RewardEntryEntity(
    id, "COIN", amount, source = source, createdAtMillis = now, market = market.key,
    doubleEligible = true, businessDay = day,
)
