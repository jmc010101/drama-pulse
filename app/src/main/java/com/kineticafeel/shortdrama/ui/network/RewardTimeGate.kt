package com.kineticafeel.shortdrama.ui.network

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import com.kineticafeel.shortdrama.BuildConfig

class RewardTimeGate(
    val ensureReady: suspend () -> Boolean,
)

val LocalRewardTimeGate = staticCompositionLocalOf {
    RewardTimeGate { true }
}

/** Dev 工具里的远端时间检测开关；prod 包始终启用。 */
object RewardTimeDebugSwitches {
    private const val PREFS_NAME = "dev_reward_time_switches"
    private const val KEY_REMOTE_TIME_CHECK_ENABLED = "remote_time_check_enabled"

    fun isRemoteTimeCheckEnabled(context: Context): Boolean =
        !BuildConfig.SHOW_LOG || prefs(context).getBoolean(KEY_REMOTE_TIME_CHECK_ENABLED, true)

    fun setRemoteTimeCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REMOTE_TIME_CHECK_ENABLED, enabled).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
