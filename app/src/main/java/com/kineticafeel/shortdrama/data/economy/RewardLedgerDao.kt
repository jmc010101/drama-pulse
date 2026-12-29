package com.kineticafeel.shortdrama.data.economy

import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 单行金币余额。
 *
 * @property id 固定为 0。
 * @property coins 当前可用的整数金币余额。
 */
@Entity(tableName = "coin_balance")
data class CoinBalanceEntity(@PrimaryKey val id: Int = 0, val coins: Long)

/**
 * 奖励及资金变动流水。余额变更和流水写入在同一事务提交。
 *
 * @property id 业务幂等键。如 task:total_drama:0、box:epochDay:claimed 或 exchangeId:cash。
 * @property asset 资产类型，COIN 表示金币，CASH 表示现金。
 * @property amount 有符号变动量。金币用整数，现金用 USD 微单位。负数表示扣减。
 * @property localAmount 交易时本币金额的十进制字符串，保留结算精度。金币流水为空。
 * @property currency 本币 ISO 4217 代码。金币固定使用 COIN。
 * @property source 业务来源，用于历史分类和埋点。
 * @property createdAtMillis 入账或扣减的 Unix 毫秒时间戳。
 * @property market 发放时的业务市场。无市场快照时为空。
 * @property baseGrantId 双倍追加对应的原始发放 ID。普通流水为空。
 * @property doubleEligible 该笔基础奖励是否支持追加双倍。实际入口还需校验活动和市场。
 * @property taskId 任务的埋点标识。与任务无关的奖励为空。
 * @property taskTarget 本档或本组的计量目标。普通累计任务用集或次，现金池观看时长用毫秒。
 * @property exchangeId 归属的兑换 ID。连接兑换的金币扣减、现金到账与转盘。
 * @property spinId 抽奖结算 ID，用于关联转盘收益和埋点。
 * @property periodId 所属现金池期次。
 * @property businessDay 用于每日限额的本地日期 epoch day。
 * @property adSessionId 可选的广告会话 ID，用于关联广告收益与金币发放。
 */
@Entity(tableName = "reward_entry", indices = [Index(value = ["source", "businessDay"]), Index("createdAtMillis")])
data class RewardEntryEntity(
    @PrimaryKey val id: String,
    val asset: String,
    val amount: Long,
    val localAmount: String? = null,
    val currency: String = asset,
    val source: String,
    val createdAtMillis: Long,
    val market: String? = null,
    val baseGrantId: String? = null,
    val doubleEligible: Boolean = false,
    val taskId: String? = null,
    val taskTarget: Long? = null,
    val exchangeId: String? = null,
    val spinId: String? = null,
    val periodId: String? = null,
    val businessDay: Long? = null,
    val adSessionId: String? = null,
)

/**
 * 成功兑换发放的转盘资格。
 *
 * @property exchangeId 发资格的兑换 ID，每一笔兑换最多一条。
 * @property businessDay 发资格时的本地日期 epoch day，当天有效。
 * @property market 发放资格的市场，领取时须与当前市场一致。
 * @property currency 中奖现金使用的本币代码。
 * @property usdRate 生成资格时的本币兑 USD 换算快照，每美元对应的本币金额。
 * @property createdAtMillis 资格发放的 Unix 毫秒时间戳。
 * @property used 激励完成并已和中奖现金一起结算。
 */
@Entity(tableName = "exchange_spin_opportunity", indices = [Index("businessDay")])
data class ExchangeSpinOpportunity(
    @PrimaryKey val exchangeId: String,
    val businessDay: Long,
    val market: String,
    val currency: String,
    val usdRate: String,
    val createdAtMillis: Long,
    val used: Boolean = false,
)

/**
 * 宝箱在某一业务日的领取进度。
 *
 * @property businessDay 当地日期的 epoch day。
 * @property claimed 当日已经到账的宝箱次数。
 * @property readyAtMillis 下一次冷却结束的 Unix 毫秒时间戳，重启后仍可对照。
 */
@Entity(tableName = "chest_claim_state")
data class ChestClaimState(
    @PrimaryKey val businessDay: Long,
    val claimed: Int,
    val readyAtMillis: Long,
)

/**
 * 播放页和 For U 共用的单行圆环状态。
 *
 * @property id 固定为 0。
 * @property round 当前待结算轮次，用作发放幂等键，成功后递增。
 * @property elapsedMillis 本轮已累计的有效播放毫秒数。
 */
@Entity(tableName = "watch_ring_state")
data class WatchRingState(@PrimaryKey val id: Int = 0, val round: Long = 0, val elapsedMillis: Long = 0)

interface RewardLedgerDao {
    @Query("SELECT coins FROM coin_balance WHERE id = 0")
    suspend fun getCoins(): Long?

    @Query("SELECT coins FROM coin_balance WHERE id = 0")
    fun observeCoins(): Flow<Long?>

    @Upsert
    suspend fun upsertCoins(balance: CoinBalanceEntity)

    @Insert
    suspend fun insertEntry(entry: RewardEntryEntity)

    @Query("SELECT * FROM reward_entry WHERE id = :id")
    suspend fun entry(id: String): RewardEntryEntity?

    @Query("SELECT * FROM reward_entry ORDER BY createdAtMillis DESC, id DESC")
    fun observeRewardEntries(): Flow<List<RewardEntryEntity>>

    @Query("SELECT COUNT(*) FROM reward_entry WHERE source = :source AND businessDay = :businessDay AND baseGrantId IS NULL")
    suspend fun countGrants(source: String, businessDay: Long): Int

    @Query("SELECT COUNT(*) FROM reward_entry WHERE source = :source AND businessDay = :businessDay AND baseGrantId IS NULL")
    fun observeGrantCount(source: String, businessDay: Long): Flow<Int>

    @Upsert
    suspend fun upsertSpinOpportunity(opportunity: ExchangeSpinOpportunity)

    @Query("SELECT * FROM exchange_spin_opportunity WHERE exchangeId = :exchangeId")
    suspend fun spinOpportunity(exchangeId: String): ExchangeSpinOpportunity?

    @Query("SELECT * FROM exchange_spin_opportunity WHERE businessDay = :day ORDER BY createdAtMillis ASC, exchangeId ASC")
    fun observeSpinOpportunities(day: Long): Flow<List<ExchangeSpinOpportunity>>

    @Query("SELECT COUNT(*) FROM exchange_spin_opportunity WHERE businessDay = :day")
    suspend fun countSpinOpportunities(day: Long): Int

    @Query("SELECT * FROM chest_claim_state WHERE businessDay = :day")
    suspend fun chestState(day: Long): ChestClaimState?

    @Upsert
    suspend fun upsertChestState(state: ChestClaimState)

    @Query("SELECT * FROM watch_ring_state WHERE id = 0")
    suspend fun watchRing(): WatchRingState?

    @Query("SELECT * FROM watch_ring_state WHERE id = 0")
    fun observeWatchRing(): Flow<WatchRingState?>

    @Upsert
    suspend fun upsertWatchRing(state: WatchRingState)
}
