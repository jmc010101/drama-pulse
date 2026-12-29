package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToLong

/**
 * 全 App 唯一的「当前广告收益」读写入口（Room 持久化）。
 *
 * - 从 0 起；后续接入广告后，由广告回调通过 [add] 累加本次收益（统一传**元 / 美元**）。
 * - 提现页特殊档位据此判定「广告收益是否覆盖该档金额」（覆盖走真正接口，否则仅本地记录）。
 *
 * 存储精度：以 **micros（1e-6 货币单位）** 存整数。广告为逐曝光高频小额累加，单笔常低于 1 分，
 * 若按分 round 会被抹掉导致系统性少计；micros 与 AdMob 原生口径一致，可无损累加。
 * 对外读写一律用**元（Double）**，与余额 / 档位金额体系在主单位边界对齐。
 */
class AdRevenueStore internal constructor(private val dao: EconomyDao) {

    /** 当前广告收益（元）。null 表示尚未从库中读出（首帧）。 */
    val revenue: Flow<Double?> = dao.observeAdRevenueMicros().map { it?.let { m -> m / MICROS_PER_UNIT } }

    /** 读取当前广告收益（元）。行不存在时视为 0。 */
    suspend fun currentAmount(): Double = (dao.getAdRevenueMicros() ?: 0L) / MICROS_PER_UNIT

    /** 累加 [amount] 元广告收益（广告回调调用），返回累加后的最新值（元）。<=0 时视为 0 delta。 */
    suspend fun add(amount: Double): Double {
        val deltaMicros = (amount * MICROS_PER_UNIT).roundToLong().coerceAtLeast(0)
        return dao.addAdRevenueMicros(deltaMicros) / MICROS_PER_UNIT
    }

    /** 扣减 [amount] 元广告收益（特殊档位提现消耗），底层按 0 兜底。返回扣减后的最新值（元）。 */
    suspend fun deduct(amount: Double): Double {
        val deltaMicros = (amount * MICROS_PER_UNIT).roundToLong().coerceAtLeast(0)
        return dao.addAdRevenueMicros(-deltaMicros) / MICROS_PER_UNIT
    }

    companion object {
        /** 1 货币主单位（元）= 1,000,000 micros。 */
        private const val MICROS_PER_UNIT = 1_000_000.0

        @Volatile
        private var instance: AdRevenueStore? = null

        fun get(context: Context): AdRevenueStore =
            instance ?: synchronized(this) {
                instance ?: AdRevenueStore(EconomyDatabase.get(context).economyDao())
                    .also { instance = it }
            }
    }
}
