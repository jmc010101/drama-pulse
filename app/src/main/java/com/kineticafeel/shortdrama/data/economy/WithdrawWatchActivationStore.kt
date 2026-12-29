package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant
import java.time.ZoneId

/**
 * 按提现档位记录观看策略首次在本机生效的自然日。
 *
 * 只有外部业务入口显式调用 [activate] 才会写入；读取 [activationDay] 不会自行启动策略。激活后即使
 * App 重启也沿用原激活日。首次激活当天始终为 Day 1，与用户自身安装日龄无关。
 */
internal class WithdrawWatchActivationStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    )

    @Synchronized
    fun activate(
        tierId: String,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ) {
        val key = KEY_PREFIX + tierId
        val todayEpochDay = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toEpochDay()
        val storedEpochDay = prefs.getLong(key, NO_EPOCH_DAY)
        if (storedEpochDay == NO_EPOCH_DAY) {
            prefs.edit().putLong(key, todayEpochDay).apply()
        }
    }

    /** 尚未被业务入口激活时返回 null；读取本身不会创建激活记录。 */
    @Synchronized
    fun activationDay(
        tierId: String,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Int? {
        val activatedEpochDay = prefs.getLong(KEY_PREFIX + tierId, NO_EPOCH_DAY)
            .takeUnless { it == NO_EPOCH_DAY }
            ?: return null
        val todayEpochDay = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toEpochDay()
        return activationDayFromEpochDays(activatedEpochDay, todayEpochDay)
    }

    private companion object {
        const val PREFS = "withdraw_watch_activation"
        const val KEY_PREFIX = "activated_epoch_day_"
        const val NO_EPOCH_DAY = Long.MIN_VALUE
    }
}

/** 激活当天为 Day 1；跨过本地自然日递增，时钟回拨时兜底保持 Day 1。 */
internal fun activationDayFromEpochDays(activatedEpochDay: Long, todayEpochDay: Long): Int =
    (todayEpochDay - activatedEpochDay + 1L)
        .coerceAtLeast(1L)
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()
