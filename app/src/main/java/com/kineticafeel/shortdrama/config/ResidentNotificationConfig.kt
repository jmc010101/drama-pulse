package com.kineticafeel.shortdrama.config

import android.content.Context
import com.kineticafeel.shortdrama.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.corekit.core.log.CoreLogger

/** A = 后台播放；B = 仅买量渠道的提现进度。缺失或非法值回退 A。 */
enum class ResidentNotificationMode(val wireValue: String) {
    A("playback"),
    B("withdraw_progress"),
}

object ResidentNotificationConfig {
    const val REMOTE_KEY = "resident_notification_mode"
    private val remote = MutableStateFlow(ResidentNotificationMode.A)
    private val effective = MutableStateFlow(ResidentNotificationMode.A)
    val mode = effective.asStateFlow()
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
        // Alarm receivers also cold-start the process; restore the activated mode before gating reminders.
        remote.value = parse(RemoteConfigCenter.getString(REMOTE_KEY))
        resolve()
    }

    suspend fun refreshFromRemote() {
        RemoteConfigCenter.awaitReady()
        val raw = RemoteConfigCenter.getString(REMOTE_KEY)
        remote.value = parse(raw)
        resolve()
        CoreLogger.d("ResidentNotification: key=$REMOTE_KEY raw=$raw remote=${remote.value.wireValue} effective=${effective.value.wireValue}")
    }

    fun debugOverride(): ResidentNotificationMode? = if (BuildConfig.SHOW_LOG) {
        prefs()?.getString("mode", null)?.let { value -> ResidentNotificationMode.entries.firstOrNull { it.wireValue == value || it.name == value } }
    } else null

    fun setDebugOverride(mode: ResidentNotificationMode?) {
        if (!BuildConfig.SHOW_LOG) return
        prefs()?.edit()?.apply { if (mode == null) remove("mode") else putString("mode", mode.wireValue) }?.apply()
        resolve()
        CoreLogger.d("ResidentNotification: debugOverride=${mode?.wireValue} effective=${effective.value.wireValue}; B requires PAID channel")
    }

    private fun resolve() { effective.value = debugOverride() ?: remote.value }
    private fun prefs() = appContext?.getSharedPreferences("resident_notification_debug", Context.MODE_PRIVATE)
    internal fun parse(raw: String): ResidentNotificationMode =
        ResidentNotificationMode.entries.firstOrNull { it.wireValue.equals(raw.trim(), ignoreCase = true) }
            ?: ResidentNotificationMode.A
}
