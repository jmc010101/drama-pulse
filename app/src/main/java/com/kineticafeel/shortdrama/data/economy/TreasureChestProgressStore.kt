package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant
import java.time.ZoneId

data class TreasureChestProgress(
    val remainingDraws: Int,
    val remainingSeconds: Int,
    val isReady: Boolean,
)

/** Shared business state for the home chest UI and notification eligibility. */
class TreasureChestProgressStore internal constructor(
    private val prefs: SharedPreferences,
) {
    @Synchronized
    fun snapshot(
        dailyDrawLimit: Int,
        countdownMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): TreasureChestProgress {
        ensureToday(nowMillis, zoneId)
        val limit = dailyDrawLimit.coerceAtLeast(0)
        val claimed = prefs.getInt(KEY_CLAIMED_COUNT, 0).coerceIn(0, limit)
        val remaining = (limit - claimed).coerceAtLeast(0)
        if (remaining == 0) return TreasureChestProgress(0, 0, false)

        val startedAt = prefs.getLong(KEY_COUNTDOWN_STARTED_AT, 0L)
            .takeIf { it > 0L }
            ?: nowMillis.also { prefs.edit().putLong(KEY_COUNTDOWN_STARTED_AT, it).apply() }
        val elapsed = (nowMillis - startedAt).coerceAtLeast(0L)
        val countdown = countdownMillis.coerceAtLeast(0L)
        val ready = elapsed >= countdown
        val remainingMillis = (countdown - elapsed).coerceAtLeast(0L)
        return TreasureChestProgress(
            remainingDraws = remaining,
            remainingSeconds = if (ready) 0 else ((remainingMillis + 999L) / 1_000L).toInt(),
            isReady = ready,
        )
    }

    @Synchronized
    fun consumeDraw(
        dailyDrawLimit: Int,
        countdownMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): TreasureChestProgress {
        val current = snapshot(dailyDrawLimit, countdownMillis, nowMillis, zoneId)
        if (!current.isReady || current.remainingDraws <= 0) return current
        val claimed = (prefs.getInt(KEY_CLAIMED_COUNT, 0) + 1).coerceIn(0, dailyDrawLimit)
        prefs.edit()
            .putInt(KEY_CLAIMED_COUNT, claimed)
            .putLong(KEY_COUNTDOWN_STARTED_AT, nowMillis)
            .apply()
        return snapshot(dailyDrawLimit, countdownMillis, nowMillis, zoneId)
    }

    private fun ensureToday(nowMillis: Long, zoneId: ZoneId) {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toString()
        if (prefs.getString(KEY_DATE, null) == today) return
        prefs.edit()
            .putString(KEY_DATE, today)
            .putInt(KEY_CLAIMED_COUNT, 0)
            .putLong(KEY_COUNTDOWN_STARTED_AT, nowMillis)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "home_treasure_chest"
        private const val KEY_DATE = "date"
        private const val KEY_CLAIMED_COUNT = "claimed_count"
        private const val KEY_COUNTDOWN_STARTED_AT = "countdown_started_at"

        @Volatile
        private var instance: TreasureChestProgressStore? = null

        fun get(context: Context): TreasureChestProgressStore =
            instance ?: synchronized(this) {
                instance ?: TreasureChestProgressStore(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
    }
}
