package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 提供本机用户日龄（1-based）。优先复用推送模块已经落下的首次打开时间；老用户若尚无该值，则用
 * PackageManager 的首次安装时间补齐，避免升级到新版本后全部重新从 Day 1 开始。
 */
internal class UserAgeStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun ageDay(
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Int = resolveUserAgeDay(
        firstOpenedAtMillis = ensureFirstOpenedAt(nowMillis),
        nowMillis = nowMillis,
        zoneId = zoneId,
    )

    @Synchronized
    private fun ensureFirstOpenedAt(nowMillis: Long): Long {
        prefs.getLong(KEY_FIRST_OPENED_AT, 0L).takeIf { it > 0L }?.let { return it }
        val firstInstallTime = runCatching {
            appContext.packageManager
                .getPackageInfo(appContext.packageName, 0)
                .firstInstallTime
        }.getOrDefault(0L)
        val initial = firstInstallTime.takeIf { it in 1..nowMillis } ?: nowMillis
        prefs.edit().putLong(KEY_FIRST_OPENED_AT, initial).apply()
        return initial
    }

    private companion object {
        // 与 ReelPerksPushIntegration.PushUserActivityStore 共用，兼容已经安装的用户。
        const val PREFS = "push_user_activity"
        const val KEY_FIRST_OPENED_AT = "first_opened_at"
    }
}

/** 首次打开所在自然日为 Day 1；跨过本地零点即进入下一日。时钟回拨时兜底保持 Day 1。 */
internal fun resolveUserAgeDay(
    firstOpenedAtMillis: Long,
    nowMillis: Long,
    zoneId: ZoneId,
): Int {
    if (firstOpenedAtMillis <= 0L) return 1
    val firstDate = Instant.ofEpochMilli(firstOpenedAtMillis).atZone(zoneId).toLocalDate()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
    return (ChronoUnit.DAYS.between(firstDate, today) + 1L)
        .coerceAtLeast(1L)
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()
}
