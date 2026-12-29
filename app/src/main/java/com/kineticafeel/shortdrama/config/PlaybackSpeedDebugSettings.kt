package com.kineticafeel.shortdrama.config

import android.content.Context
import com.kineticafeel.shortdrama.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 开发工具的全局播放倍速；null 表示由各播放器自行控制。 */
class PlaybackSpeedDebugSettings private constructor(context: Context) {
    private val prefs = if (BuildConfig.SHOW_LOG) {
        context.applicationContext.getSharedPreferences("dev_playback_speed", Context.MODE_PRIVATE)
    } else null
    private val currentOverride = MutableStateFlow(
        prefs?.getFloat("speed", 0f)?.takeIf { it in OPTIONS },
    )
    val speedOverride = currentOverride.asStateFlow()

    fun setOverride(speed: Float?) {
        if (!BuildConfig.SHOW_LOG) return
        require(speed == null || speed in OPTIONS)
        prefs?.edit()?.apply {
            if (speed == null) remove("speed") else putFloat("speed", speed)
        }?.apply()
        currentOverride.value = speed
    }

    companion object {
        val OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)

        @Volatile
        private var instance: PlaybackSpeedDebugSettings? = null

        fun get(context: Context): PlaybackSpeedDebugSettings =
            instance ?: synchronized(this) {
                instance ?: PlaybackSpeedDebugSettings(context).also { instance = it }
            }
    }
}
