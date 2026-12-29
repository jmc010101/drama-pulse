package com.kineticafeel.shortdrama.data.economy

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * OkSpin 待上报广告收益，与金币流水和收益余额同事务保存。
 *
 * @property id 会话对应的金币发放 ID，也是上报去重键。
 * @property value 单次有效游玩的广告收益，单位为 USD，等于市场 eCPM 除以 1000。
 * @property market 开启会话时的市场。
 * @property languageTag 开启会话时的 App 语言标签，供上报服务归因。
 * @property createdAtMillis 达标结算的 Unix 毫秒时间戳。
 * @property retryCount 已排过的重试次数，用于限流退避。
 * @property nextAttemptAtMillis 下次允许上报的 Unix 毫秒时间戳，0 表示可立即尝试。
 * @property inFlight 请求已开始且结果尚未确认。进程中断后不重发结果未知的请求。
 */
@Entity(tableName = "okspin_payout")
internal data class OkSpinPayoutEntity(
    @PrimaryKey val id: String,
    val value: Double,
    val market: String,
    val languageTag: String,
    val createdAtMillis: Long,
    val retryCount: Int = 0,
    val nextAttemptAtMillis: Long = 0,
    val inFlight: Boolean = false,
)

@Dao
internal interface OkSpinPayoutDao {
    @Insert
    suspend fun insert(event: OkSpinPayoutEntity)

    @Query("SELECT * FROM okspin_payout ORDER BY createdAtMillis, id LIMIT 1")
    suspend fun first(): OkSpinPayoutEntity?

    @Query("UPDATE okspin_payout SET retryCount = :retryCount, nextAttemptAtMillis = :nextAttemptAtMillis, inFlight = :inFlight WHERE id = :id")
    suspend fun updateDelivery(id: String, retryCount: Int, nextAttemptAtMillis: Long, inFlight: Boolean)

    @Query("DELETE FROM okspin_payout WHERE id = :id")
    suspend fun remove(id: String)
}
