package com.kineticafeel.shortdrama.data.economy

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 按市场保存的现金池期次及结算快照。
 *
 * @property id 期次主键，由市场和本地开始日期拼接。
 * @property market 本期适用的业务市场。
 * @property currency 本期奖金的本币代码。
 * @property usdRate 每美元对应的本币金额，创建期次时冻结。
 * @property startsOn 开始日期的 epoch day，用于模拟人数与每日进度归属。
 * @property dayCount 本期包含的本地自然日数量。
 * @property zoneId 开期时记录的业务时区 ID，用于还原当地零点。
 * @property startsAtMillis 本期起点的 Unix 毫秒时间戳，包含该时刻。
 * @property endsAtMillis 本期截止的 Unix 毫秒时间戳，该时刻归入下一期。
 * @property configJson 创建期次时生效的现金池配置快照。
 * @property qualifiedEpisodes 本期达到有效观看比例的去重集数。
 * @property extraMultiplier 完成活动任务累计增加的个人权重，使用十进制字符串。
 * @property finalPrize 已冻结的本币奖金。尚未产生可领现金时为空。
 * @property claimed 本期已领取或已按无奖结清。
 * @property joinedAtMillis 用户加入本期的时刻，未加入时为空。
 */
@Entity(tableName = "cash_pool_period", indices = [Index("market", "startsAtMillis")])
internal data class CashPoolPeriodEntity(
    @PrimaryKey val id: String,
    val market: String,
    val currency: String,
    val usdRate: String,
    val startsOn: Long,
    val dayCount: Int,
    val zoneId: String,
    val startsAtMillis: Long,
    val endsAtMillis: Long,
    val configJson: String,
    val qualifiedEpisodes: Int = 0,
    val extraMultiplier: String = "0",
    val finalPrize: String? = null,
    val claimed: Boolean = false,
    val joinedAtMillis: Long? = null,
)

/**
 * 当期每集观看记录。
 *
 * @property periodId 覆盖记录所属的现金池期次。
 * @property dramaId 短剧服务端 ID。
 * @property episodeIndex 从 1 开始的剧集编号。
 * @property coverage 本期实际播放的去重媒体区间。
 * @property qualified 是否达到当期的有效观看门槛，每集每期只计数一次。
 * @property elapsedMillis 本期累计的前台播放耗时。
 * @property watchThresholdAtMillis 本期实际播放首次满 30 秒的时刻。
 * @property naturalEndAtMillis 与片尾证据对应的实际结束时刻，确认完播后保留首次达标时间。
 */
@Entity(tableName = "cash_pool_episode", primaryKeys = ["periodId", "dramaId", "episodeIndex"])
internal data class CashPoolEpisodeEntity(
    val periodId: String,
    val dramaId: String,
    val episodeIndex: Int,
    val coverage: String,
    val qualified: Boolean,
    @ColumnInfo(defaultValue = "0") val elapsedMillis: Long = 0,
    val naturalEndPositionMillis: Long? = null,
    @ColumnInfo(defaultValue = "0") val contentComplete: Boolean = false,
    val watchThresholdAtMillis: Long? = null,
    val naturalEndAtMillis: Long? = null,
)

/**
 * 本期活动任务的未满一组进度。
 *
 * @property periodId 所属期次。
 * @property taskId 活动任务 ID，对应 cash_prize_pool_config.task_rewards。
 * @property progress 当前轮的有效计量，未满一组可跨日。
 */
@Entity(tableName = "cash_pool_task", primaryKeys = ["periodId", "taskId"])
internal data class CashPoolTaskEntity(
    val periodId: String,
    val taskId: String,
    val progress: Long = 0,
)

/**
 * 有日上限的现金池任务按业务日记录额度。
 *
 * @property periodId 所属期次。
 * @property taskId 活动任务 ID。
 * @property businessDay 按期次时区计算的日期 epoch day。
 * @property claimedGroups 这一天实际领取的金币组数。
 */
@Entity(tableName = "cash_pool_daily_task", primaryKeys = ["periodId", "taskId", "businessDay"])
internal data class CashPoolDailyTaskEntity(
    val periodId: String,
    val taskId: String,
    val businessDay: Long,
    val claimedGroups: Long = 0,
)

/** 达标时锁定本轮可领内容，领取时结算；只含倍率的轮次在达标日有效。 */
@Entity(tableName = "cash_pool_task_round", indices = [Index("periodId", "taskId", "businessDay")])
internal data class CashPoolTaskRoundEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val periodId: String,
    val taskId: String,
    val businessDay: Long,
    val coinEligible: Boolean,
    val claimedAtMillis: Long? = null,
)

/** 现金池行为去重。grantId 使用原发奖流水 ID 或当期完剧 ID，重复事件不推进进度。 */
@Entity(tableName = "cash_pool_action")
internal data class CashPoolActionEntity(@PrimaryKey val grantId: String)

@Dao
internal interface CashPoolDao {
    @Query("SELECT * FROM cash_pool_period WHERE market = :market ORDER BY startsAtMillis DESC LIMIT 1")
    suspend fun latest(market: String): CashPoolPeriodEntity?

    @Query("SELECT * FROM cash_pool_period WHERE id = :id")
    suspend fun period(id: String): CashPoolPeriodEntity?

    @Query("SELECT * FROM cash_pool_period WHERE market = :market AND finalPrize IS NOT NULL AND claimed = 0 ORDER BY endsAtMillis ASC LIMIT 1")
    suspend fun pendingPrize(market: String): CashPoolPeriodEntity?

    @Upsert
    suspend fun upsertPeriod(period: CashPoolPeriodEntity)

    @Query("SELECT * FROM cash_pool_period WHERE market = :market ORDER BY startsAtMillis DESC")
    fun observePeriods(market: String): Flow<List<CashPoolPeriodEntity>>

    @Query("SELECT * FROM cash_pool_episode WHERE periodId = :periodId AND dramaId = :dramaId AND episodeIndex = :episodeIndex")
    suspend fun episode(periodId: String, dramaId: String, episodeIndex: Int): CashPoolEpisodeEntity?

    /** 仅当全剧每集都已完播时，返回最后一集实际完成的时刻。 */
    @Query("""
        SELECT CASE WHEN COUNT(*) = :totalEpisodes THEN MAX(naturalEndAtMillis) END
        FROM cash_pool_episode WHERE periodId = :periodId AND dramaId = :dramaId
        AND episodeIndex BETWEEN 1 AND :totalEpisodes AND contentComplete = 1
    """)
    suspend fun dramaCompletedAt(periodId: String, dramaId: String, totalEpisodes: Int): Long?

    @Upsert
    suspend fun upsertEpisode(episode: CashPoolEpisodeEntity)

    @Query("SELECT * FROM cash_pool_task WHERE periodId = :periodId")
    suspend fun tasks(periodId: String): List<CashPoolTaskEntity>

    @Query("SELECT * FROM cash_pool_task WHERE periodId = :periodId AND taskId = :taskId")
    suspend fun task(periodId: String, taskId: String): CashPoolTaskEntity?

    @Upsert
    suspend fun upsertTask(task: CashPoolTaskEntity)

    @Query("SELECT * FROM cash_pool_daily_task WHERE periodId = :periodId AND taskId = :taskId AND businessDay = :day")
    suspend fun dailyTask(periodId: String, taskId: String, day: Long): CashPoolDailyTaskEntity?

    @Upsert
    suspend fun upsertDailyTask(task: CashPoolDailyTaskEntity)

    @Query("SELECT * FROM cash_pool_task_round WHERE periodId = :periodId AND taskId = :taskId AND claimedAtMillis IS NULL AND businessDay <= :day AND (coinEligible = 1 OR businessDay = :day) ORDER BY id LIMIT 1")
    suspend fun pendingRound(periodId: String, taskId: String, day: Long): CashPoolTaskRoundEntity?

    @Query("SELECT * FROM cash_pool_task_round WHERE periodId = :periodId AND taskId = :taskId AND businessDay = :day ORDER BY id DESC LIMIT 1")
    suspend fun latestRoundOnDay(periodId: String, taskId: String, day: Long): CashPoolTaskRoundEntity?

    @Query("SELECT claimedAtMillis FROM cash_pool_task_round WHERE periodId = :periodId AND taskId = :taskId AND claimedAtMillis IS NOT NULL ORDER BY id DESC LIMIT 1")
    suspend fun lastRoundClaimTime(periodId: String, taskId: String): Long?

    @Insert
    suspend fun insertRound(round: CashPoolTaskRoundEntity)

    @Query("UPDATE cash_pool_task_round SET claimedAtMillis = :atMillis WHERE id = :id")
    suspend fun markRoundClaimed(id: Long, atMillis: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAction(action: CashPoolActionEntity): Long
}
