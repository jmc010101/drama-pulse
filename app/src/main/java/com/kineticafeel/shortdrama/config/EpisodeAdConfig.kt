package com.kineticafeel.shortdrama.config

import android.content.Context
import com.kineticafeel.shortdrama.ad.RemaxAds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 剧集入场和切集使用的全屏广告类型。 */
enum class EpisodeAdType {
    REWARDED,
    INTERSTITIAL,
}

/** 剧集广告类型的 Firebase Remote Config 约定。 */
object EpisodeAdConfig {
    /**
     * 字符串参数：`rewarded` / `interstitial`。
     * 缺省、空值或非法值都回退到插页广告。
     */
    const val REMOTE_KEY = "episode_ad_type"

    val DEFAULT_TYPE = EpisodeAdType.INTERSTITIAL

    suspend fun resolve(): EpisodeAdType {
        RemoteConfigCenter.awaitReady()
        return withContext(Dispatchers.IO) {
            parse(RemaxAds.readValue(REMOTE_KEY) ?: RemoteConfigCenter.getString(REMOTE_KEY))
        }
    }

    internal fun parse(rawValue: String): EpisodeAdType = when (rawValue.trim().lowercase()) {
        "interstitial" -> EpisodeAdType.INTERSTITIAL
        "rewarded" -> EpisodeAdType.REWARDED
        else -> DEFAULT_TYPE
    }
}

/** Dev Tools 对剧集广告类型的本地覆盖，null 表示跟随在线参数。 */
object EpisodeAdDebugSettings {
    private const val PREFS_NAME = "dev_episode_ad_settings"
    private const val KEY_TYPE_OVERRIDE = "episode_ad_type_override"

    fun getTypeOverride(context: Context): EpisodeAdType? = when (
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TYPE_OVERRIDE, null)
    ) {
        "rewarded" -> EpisodeAdType.REWARDED
        "interstitial" -> EpisodeAdType.INTERSTITIAL
        else -> null
    }

    fun setTypeOverride(context: Context, type: EpisodeAdType?) {
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
        when (type) {
            EpisodeAdType.REWARDED -> editor.putString(KEY_TYPE_OVERRIDE, "rewarded")
            EpisodeAdType.INTERSTITIAL -> editor.putString(KEY_TYPE_OVERRIDE, "interstitial")
            null -> editor.remove(KEY_TYPE_OVERRIDE)
        }
        editor.apply()
    }
}
