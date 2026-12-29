package com.kineticafeel.shortdrama.ui.guide

import android.content.Context

/**
 * 首页首次使用引导的「已展示过」标记（SharedPreferences），安装周期内只展示一次，展示即标记。
 */
class GuideStore private constructor(context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isHomeGuideShown(): Boolean = prefs.getBoolean(KEY_HOME_SHOWN, false)

    fun markHomeGuideShown() {
        prefs.edit().putBoolean(KEY_HOME_SHOWN, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "first_use_guide"
        private const val KEY_HOME_SHOWN = "home_shown"
        @Volatile
        private var instance: GuideStore? = null

        fun get(context: Context): GuideStore =
            instance ?: synchronized(this) {
                instance ?: GuideStore(context.applicationContext).also { instance = it }
            }
    }
}
