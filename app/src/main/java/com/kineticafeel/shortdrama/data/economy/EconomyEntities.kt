package com.kineticafeel.shortdrama.data.economy

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey

/**
 * 表 balance：全 App 唯一的现金余额（Tasks 顶部与 Profile 余额卡共用同一行）。
 *
 * @property id 单行主键，固定为 0。
 * @property amountMicros 现金余额，以 USD 微单位存整数，保留兑换产生的分以下尾数。
 */
@Entity(tableName = "balance")
data class BalanceEntity(
    @PrimaryKey val id: Int = 0,
    val amountMicros: Long = 0,
)

/**
 * 表 task_counter：每个任务一行，含累计任务和两项一次性权限任务。
 *
 * @param taskId      任务标识，对应 daily_tasks_config.json 的 "id"
 * @param count       观看集数、解锁集数、开箱次数或授权达标值；授权成功时仅更新此字段。
 * @param claimedTier 已领取的档位数（0 表示一档未领；每领一档 +1，对应奖励已累加进余额）
 */
@Entity(tableName = "episode_watch", primaryKeys = ["dramaId", "episodeIndex"])
data class EpisodeWatchEntity(
    val dramaId: String,
    val episodeIndex: Int,
    val elapsedMillis: Long = 0,
    @ColumnInfo(defaultValue = "''") val coverage: String = "",
    val naturalEndPositionMillis: Long? = null,
    @ColumnInfo(defaultValue = "0") val counted: Boolean = false,
    @ColumnInfo(defaultValue = "0") val effectiveWatch: Boolean = false,
    @ColumnInfo(defaultValue = "0") val contentComplete: Boolean = false,
)

@Entity(tableName = "task_counter")
data class TaskCounterEntity(
    @PrimaryKey val taskId: String,
    val count: Int = 0,
    val claimedTier: Int = 0,
)

/**
 * 表 check_in：每日签到进度。单行表，主键恒为 0。连续签到模型（不再按安装日计）。
 *
 * @param id                  单行主键，固定为 0。
 * @param streakCount         最近一次签到所在周期的天数，1 起算。
 * @param lastCheckInEpochDay 上次签到那天的 epoch-day（本地时区，见
 *        [com.kineticafeel.shortdrama.ui.screens.tasks.CheckInController]）；-1 表示从未签到。
 *        用它与今天比较判定连续 / 中断：差 1 天为连续，≥2 天为中断（streak 重置）。
 * @param maxStreakCount      历史最高连续签到天数（单调不减）。用于提现页「连续签到解锁档位」：一旦
 *        达到某档门槛即永久解锁，之后断签也不再重新锁定。每次签到推进时取 max(旧值, 新 streak)。
 */
@Entity(tableName = "check_in")
data class CheckInEntity(
    @PrimaryKey val id: Int = 0,
    val streakCount: Int = 0,
    val lastCheckInEpochDay: Long = -1L,
    val maxStreakCount: Int = 0,
)

internal fun CheckInEntity.currentCycleStreak(today: Long, days: Int): Int =
    if (lastCheckInEpochDay == today || (lastCheckInEpochDay == today - 1 && streakCount < days)) {
        streakCount.coerceIn(0, days)
    } else 0

/**
 * 表 ad_revenue：当前广告收益。单行表，主键恒为 0。
 *
 * @property id 单行主键，固定为 0。
 * @property amountMicros 尚未用于结算的广告收益，单位为 USD 微单位。由广告回调及 OkSpin 达标增加，
 * 用于特殊提现资格和旧抽奖的广告收益判定。
 */
@Entity(tableName = "ad_revenue")
data class AdRevenueEntity(
    @PrimaryKey val id: Int = 0,
    val amountMicros: Long = 0,
)

/**
 * 表 withdraw_state：提现页的单行状态。单行表，主键恒为 0。
 *
 * @param id 单行主键，固定为 0。
 * @param watchBaselineCount 上次重置提现观看进度时的累计集数，包含看剧集数和广告折算集数。
 *        提现门槛按累计集数减去该基线计算。
 */
@Entity(tableName = "withdraw_state")
data class WithdrawStateEntity(
    @PrimaryKey val id: Int = 0,
    val watchBaselineCount: Int = 0,
)

/**
 * 已激活观看策略的「观看达标 → 等待之后某日签到」循环状态。
 *
 * @property tierId 提现档位的稳定 ID，一档最多一条。
 * @property waitingSinceEpochDay 开始等待签到的本地 epoch day。后续签到日期须严格晚于该值。
 * @property resetWatchProgressOnCheckIn 后续签到完成本轮时是否重置本档的观看进度。
 */
@Entity(tableName = "withdraw_watch_cycle")
data class WithdrawWatchCycleEntity(
    @PrimaryKey val tierId: String,
    val waitingSinceEpochDay: Long,
    val resetWatchProgressOnCheckIn: Boolean,
)

/**
 * 表 withdrawal_record：一条提现记录（提现记录页数据源）。
 *
 * @param id              自增主键
 * @param tierId          提现档位稳定 id；旧版本记录为空。真实提现次数按此字段归档，避免金额调整后串档。
 * @param amountCents     提现申请金额，单位为 USD 分。实际扣款以 debitedBalanceMicros 为准。
 * @param method          收款方式（如 "PIX"）
 * @param account         用于记录页展示的收款账号文本。
 * @param serverRecordNo  服务端提现记录号；仅真实接口提交成功的记录有值，用于与 payoutv2/records 对账
 * @param status          状态，对应 [com.kineticafeel.shortdrama.data.economy.WithdrawalStatus] 的 wire 值
 * @param createdAtMillis 申请时间（Unix 毫秒），用于按月分组与展示。
 * @param originalCurrencyCode 提交时的收款币种。没有原币快照时为空。
 * @param originalAmountCents 提交时的本币金额，单位为百分之一货币单位。
 * @param failureReason 失败状态的服务端原因，用于姓名更正判定及详情展示。
 * @param nameMismatchRefundEligible 该笔实名巴西或印尼提现是否具备姓名不符退款资格。
 * @param debitedBalanceMicros 本次实际扣除的现金余额，单位为 USD 微单位。
 * @param debitedAdRevenueMicros 本次实际扣除的广告收益，单位为 USD 微单位。
 * @param consumedWatchEpisodes 本次实际消耗的有效观看集数。退款按此值归还进度。
 * @param consumedLotteryWatchThreshold 本次消费的抽奖门槛快照，0 为豁免，空表示未消费权益。
 * @param nameMismatchRefunded 是否已返还原订单的现金、收益和观看进度，供重复回调去重。
 * @param settlementKey 提现事务的结算幂等键。真实订单以市场和服务端单号组合。
 * @param marketKey 提交时的市场快照，用于区分市场和还原流水。
 */
@Entity(tableName = "withdrawal_record", indices = [androidx.room.Index(value = ["settlementKey"], unique = true)])
data class WithdrawalRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountCents: Long,
    val method: String,
    val account: String,
    val serverRecordNo: String? = null,
    val status: String,
    val createdAtMillis: Long,
    val tierId: String? = null,
    val originalCurrencyCode: String? = null,
    val originalAmountCents: Long? = null,
    val failureReason: String? = null,
    @ColumnInfo(defaultValue = "0") val nameMismatchRefundEligible: Boolean = false,
    @ColumnInfo(defaultValue = "0") val debitedBalanceMicros: Long = 0,
    @ColumnInfo(defaultValue = "0") val debitedAdRevenueMicros: Long = 0,
    @ColumnInfo(defaultValue = "0") val consumedWatchEpisodes: Int = 0,
    val consumedLotteryWatchThreshold: Int? = null,
    @ColumnInfo(defaultValue = "0") val nameMismatchRefunded: Boolean = false,
    val settlementKey: String? = null,
    val marketKey: String? = null,
)
