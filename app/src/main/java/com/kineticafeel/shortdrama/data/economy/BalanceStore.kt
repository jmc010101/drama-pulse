package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlin.math.roundToLong

/**
 * 提现等既有调用方的现金余额入口。Room 使用 USD 微单位，兼容接口返回美元金额。
 * 业务发奖使用 RewardWallet，将余额与流水在同一事务内提交。
 */
class BalanceStore internal constructor(private val dao: EconomyDao) {

    /** 订阅时初始化余额行，展示端直接读取账本微单位以保留换汇精度。 */
    internal val cashMicros: Flow<Long?> = dao.observeBalanceMicros()
        .onStart { ensureSeeded() }

    /** 兼容提现校验等既有调用方使用的美元金额。 */
    val balance: Flow<Double?> = cashMicros.map { it?.let { c -> c / 1_000_000.0 } }

    /** 确保已播种（行不存在则写入初始值）。进入相关页面时调用一次即可。 */
    suspend fun ensureSeeded() {
        dao.ensureSeeded(SEED_MICROS)
    }

    /** 读取现金余额，首次访问时从 [SEED_MICROS] 初始化。 */
    suspend fun currentAmount(): Double = dao.ensureSeeded(SEED_MICROS) / 1_000_000.0

    /** 供开发工具调整测试现金余额，返回更新后的美元金额。 */
    suspend fun add(amount: Double): Double {
        val deltaMicros = (amount * 1_000_000).roundToLong()
        return dao.addBalanceMicros(deltaMicros, SEED_MICROS) / 1_000_000.0
    }

    /** 供开发工具扣减测试现金余额，最低为零。 */
    suspend fun deduct(amount: Double): Double {
        val deltaMicros = (amount * 1_000_000).roundToLong().coerceAtLeast(0)
        return dao.addBalanceMicros(-deltaMicros, SEED_MICROS) / 1_000_000.0
    }

    companion object {
        /** 首次安装的现金余额（USD 微单位）。 */
        const val SEED_MICROS: Long = 0L

        @Volatile
        private var instance: BalanceStore? = null

        fun get(context: Context): BalanceStore =
            instance ?: synchronized(this) {
                instance ?: BalanceStore(EconomyDatabase.get(context).economyDao())
                    .also { instance = it }
            }
    }
}
