package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 抽奖（Tasks 页第二天 / 第七天签到触发）的本地运行态快照。配置（奖品 / 关联档位）是静态的，**本对象是
 * 「这个用户中没中」的个人进度**，二者解耦。抽奖弹框的「是否展示」由 Tasks 页本地状态驱动（不持久化），
 * 本对象只持久化「结果」对提现页的两项影响。
 *
 * @param drawn    抽奖已完成过（无论中奖与否）：**永久**置位，提现页据此激活 lotteryGated 档位
 *                 （tier_02）的展示（需求「抽奖结束后无论是否中奖都激活 tier_02」）。
 * @param pendingWatchThreshold 已中奖、且下一次观看门槛权益尚未消费时的门槛快照：0 = 完全豁免，
 *                 正数 = 下次固定观看集数，null = 无待消费权益。只在 lotteryGated 档成功提现后清零。
 */
data class LotteryState(
    val drawn: Boolean = false,
    val pendingWatchThreshold: Int? = null,
)

/**
 * 抽奖运行态的唯一读写入口（SharedPreferences 持久化）。
 *
 * 设计同 [com.kineticafeel.shortdrama.ui.screens.withdraw.PaymentAccountStore]：字段少、需跨会话保留、
 * 非高频，故用 SharedPreferences（不进 Room，避免动经济库 schema / 触发破坏性迁移）。状态经 [state]
 * StateFlow 实时驱动提现页（档位激活 / 下一次观看门槛权益）。
 */
class LotteryStore internal constructor(private val prefs: SharedPreferences) {

    private val _state = MutableStateFlow(read())

    /** 当前抽奖运行态。 */
    val state: StateFlow<LotteryState> = _state.asStateFlow()

    /** 读取当前态快照（非 Compose 场景用，如提现执行时读权威值）。 */
    fun current(): LotteryState = _state.value

    /**
     * 抽奖完成（结果产生时调用）：永久置 [LotteryState.drawn]；若 [grantedWatchThreshold] 非 null 且当前
     * 没有待消费权益，则快照为下一次该档的观看门槛。已有权益未使用时保持原值，不被后续抽奖覆盖。
     */
    @Synchronized
    fun markDrawn(grantedWatchThreshold: Int?) {
        val editor = prefs.edit().putBoolean(KEY_DRAWN, true)
        if (current().pendingWatchThreshold == null && grantedWatchThreshold != null) {
            editor.putInt(KEY_PENDING_WATCH_THRESHOLD, grantedWatchThreshold.coerceAtLeast(0))
        }
        persist(editor)
    }

    /** 消费下一次观看门槛权益（lotteryGated 档位提现成功后调用）。 */
    @Synchronized
    fun consumeNextWatchBenefit() {
        if (current().pendingWatchThreshold == null) return
        persist(removeNextBenefit(prefs.edit()))
    }

    /** Room keeps the durable intent; this receipt makes replay after a process restart safe. */
    @Synchronized
    internal fun consumeForWithdrawal(orderId: Long) {
        val receipt = "withdraw_consumed_$orderId"
        if (prefs.getBoolean(receipt, false)) return
        persist(removeNextBenefit(prefs.edit()).putBoolean(receipt, true), durable = true)
    }

    @Synchronized
    internal fun refundForWithdrawal(orderId: Long, threshold: Int) {
        val receipt = "withdraw_refunded_$orderId"
        if (prefs.getBoolean(receipt, false)) return
        // Queue returned benefits so an intervening lottery win or another refund is preserved.
        val editor = prefs.edit().putBoolean(receipt, true)
        // If the process stopped before consuming this order's benefit, it is still present.
        // Do not consume a different/new benefit later, and do not grant a duplicate refund.
        if (prefs.getBoolean("withdraw_consumed_$orderId", false)) {
            val returned = returnedBenefits().toMutableSet().apply { add("$orderId:$threshold") }
            editor.putStringSet(KEY_RETURNED_BENEFITS, returned).putBoolean(KEY_DRAWN, true)
        }
        persist(editor, durable = true)
    }

    private fun returnedBenefits(): List<String> =
        prefs.getStringSet(KEY_RETURNED_BENEFITS, emptySet()).orEmpty()
            .sortedBy { it.substringBefore(':').toLong() }

    private fun removeNextBenefit(editor: SharedPreferences.Editor): SharedPreferences.Editor {
        if (prefs.getInt(KEY_PENDING_WATCH_THRESHOLD, NO_PENDING_THRESHOLD) >= 0) {
            editor.putInt(KEY_PENDING_WATCH_THRESHOLD, NO_PENDING_THRESHOLD)
        } else {
            editor.putStringSet(KEY_RETURNED_BENEFITS, returnedBenefits().drop(1).toMutableSet())
        }
        return editor
    }

    private fun persist(editor: SharedPreferences.Editor, durable: Boolean = false) {
        if (durable) check(editor.commit()) { "Cannot persist lottery benefit receipt" }
        else editor.apply() // Preserve asynchronous writes on normal lottery/UI paths.
        _state.value = read()
    }

    private fun read(): LotteryState = LotteryState(
        drawn = prefs.getBoolean(KEY_DRAWN, false),
        pendingWatchThreshold = prefs.getInt(KEY_PENDING_WATCH_THRESHOLD, NO_PENDING_THRESHOLD)
            .takeIf { it >= 0 }
            ?: returnedBenefits().firstOrNull()?.substringAfter(':')?.toInt(),
    )

    companion object {
        private const val PREFS_NAME = "lottery_state"
        private const val KEY_DRAWN = "drawn"
        private const val KEY_PENDING_WATCH_THRESHOLD = "pending_watch_threshold"
        private const val KEY_RETURNED_BENEFITS = "returned_watch_benefits"
        private const val NO_PENDING_THRESHOLD = -1

        @Volatile
        private var instance: LotteryStore? = null

        fun get(context: Context): LotteryStore =
            instance ?: synchronized(this) {
                instance ?: LotteryStore(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
    }
}
