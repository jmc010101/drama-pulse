package com.kineticafeel.push

import android.content.Context

/** Local developer overrides. Persisted values are ignored unless the host explicitly enables them. */
object PushDebugSettings {
    const val MIN_INTERVAL_SECONDS: Long = 0L
    const val MAX_INTERVAL_SECONDS: Long = 86_400L

    @Volatile
    private var enabled: Boolean = false

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    internal fun isEnabled(): Boolean = enabled

    fun minIntervalOverrideSeconds(context: Context): Long? {
        if (!enabled) return null
        val value = prefs(context).getLong(KEY_MIN_INTERVAL_SECONDS, NO_OVERRIDE)
        return value.takeIf { it in MIN_INTERVAL_SECONDS..MAX_INTERVAL_SECONDS }
    }

    fun effectiveMinIntervalSeconds(context: Context): Long =
        minIntervalOverrideSeconds(context) ?: PushCenter.configuredMinIntervalSeconds()

    /** Pass null to restore the value from the active policy JSON. */
    fun setMinIntervalOverrideSeconds(context: Context, seconds: Long?) {
        if (!enabled) return
        require(seconds == null || seconds in MIN_INTERVAL_SECONDS..MAX_INTERVAL_SECONDS) {
            "Push interval must be between $MIN_INTERVAL_SECONDS and $MAX_INTERVAL_SECONDS seconds"
        }
        prefs(context).edit().apply {
            if (seconds == null) remove(KEY_MIN_INTERVAL_SECONDS) else putLong(KEY_MIN_INTERVAL_SECONDS, seconds)
        }.apply()
    }

    /** Clears cooldowns, daily counts, retention stages and FCM event de-duplication. */
    fun clearDeliveryRecords(): Boolean {
        if (!enabled) return false
        return PushCenter.clearDeliveryRecords()
    }

    private fun prefs(context: Context) =
        context.appContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val PREFS = "push_debug_settings"
    private const val KEY_MIN_INTERVAL_SECONDS = "min_interval_seconds"
    private const val NO_OVERRIDE = -1L
}
