package com.kineticafeel.push

import android.content.Context
import java.time.Instant
import java.time.ZoneId

internal class PushLedger(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun cooldownRemainingMillis(nowMillis: Long, intervalSeconds: Long): Long =
        pushCooldownRemainingMillis(
            lastShownMillis = prefs.getLong(KEY_LAST_SHOWN, Long.MIN_VALUE),
            nowMillis = nowMillis,
            intervalSeconds = intervalSeconds,
        )

    @Synchronized
    fun dailyCount(quotaKey: String, nowMillis: Long): Int =
        prefs.getInt(dailyKey(quotaKey, nowMillis), 0)

    @Synchronized
    fun hasSeenOnce(key: String): Boolean = stringSet(KEY_ONCE).contains(key)

    @Synchronized
    fun hasExternalEvent(key: String): Boolean = stringSet(KEY_EXTERNAL).contains(key)

    @Synchronized
    fun markExternalEvent(key: String) {
        saveBoundedSet(KEY_EXTERNAL, key)
    }

    @Synchronized
    fun recordShown(
        quotaKey: String,
        onceKey: String?,
        nowMillis: Long,
    ) {
        val key = dailyKey(quotaKey, nowMillis)
        prefs.edit()
            .putLong(KEY_LAST_SHOWN, nowMillis)
            .putInt(key, prefs.getInt(key, 0) + 1)
            .apply()
        onceKey?.let { saveBoundedSet(KEY_ONCE, it) }
        cleanOldDailyKeys(nowMillis)
    }

    @Synchronized
    fun clearAll(): Boolean = prefs.edit().clear().commit()

    private fun dailyKey(quotaKey: String, nowMillis: Long): String {
        val day = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        return "daily_${day}_$quotaKey"
    }

    private fun stringSet(key: String): MutableSet<String> =
        prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()

    private fun saveBoundedSet(key: String, value: String) {
        val values = stringSet(key)
        if (values.size >= MAX_SEEN_KEYS) values.clear()
        values += value
        prefs.edit().putStringSet(key, values).apply()
    }

    private fun cleanOldDailyKeys(nowMillis: Long) {
        val currentDay = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        val staleKeys = prefs.all.keys.filter { it.startsWith("daily_") && !it.startsWith("daily_${currentDay}_") }
        if (staleKeys.isEmpty()) return
        prefs.edit().also { editor -> staleKeys.forEach(editor::remove) }.apply()
    }

    private companion object {
        const val PREFS = "push_delivery_ledger"
        const val KEY_LAST_SHOWN = "last_push_shown"
        const val KEY_ONCE = "once_keys"
        const val KEY_EXTERNAL = "external_event_ids"
        const val MAX_SEEN_KEYS = 200
    }
}

internal fun pushCooldownRemainingMillis(
    lastShownMillis: Long,
    nowMillis: Long,
    intervalSeconds: Long,
): Long {
    if (intervalSeconds <= 0L || lastShownMillis == Long.MIN_VALUE || nowMillis < lastShownMillis) return 0L
    return (intervalSeconds * 1_000L - (nowMillis - lastShownMillis)).coerceAtLeast(0L)
}
