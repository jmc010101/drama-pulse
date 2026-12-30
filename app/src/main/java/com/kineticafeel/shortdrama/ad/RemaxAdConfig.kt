package com.kineticafeel.shortdrama.ad

import android.content.SharedPreferences
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.config.RemoteConfigCenter
import com.kineticafeel.shortdrama.data.cacheHash
import com.remax.ads.AdConfig
import com.remax.ads.AdFormat
import com.remax.ads.Credentials
import com.remax.ads.Placement
import com.remax.ads.Platform
import com.remax.ads.Slot
import com.remax.ads.SlotPolicy
import com.remax.config.remote.ConfigSource
import com.remax.config.remote.RemoteConfig
import org.json.JSONObject
import org.json.JSONTokener

/** 读已激活的加密或明文值。复用应用的首次拉取，不再由广告 SDK 另发一次 fetchAndActivate。 */
internal class AppAdConfigSource(
    private val firebase: ConfigSource,
    private val awaitFetch: suspend () -> Boolean = {
        RemoteConfigCenter.awaitReady()
        RemoteConfigCenter.fetchSucceeded
    },
) : ConfigSource {
    override fun read(key: String): String? = when (key) {
        // 旧开关读取失败时必须关闭。返回有效的空对象，避免 SDK 恢复上次允许展示的缓存。
        "ad_slot_switch" -> slotSwitchJson(runCatching { firebase.read(key) }.getOrNull())
        "adConfigNaturalJson", "adConfigPaidJson" -> channelConfigJson(firebase.read(key))
        else -> firebase.read(key)
    }

    override suspend fun refresh() {
        check(awaitFetch()) { "应用在线参数拉取失败，沿用已激活值和缓存" }
    }
}

/** JSONObject / JSONArray 单独构造会忽略尾部脏数据，整段解析成功后才允许写回缓存。 */
internal fun String?.adConfigJsonValue(): Any? {
    if (isNullOrBlank()) return null
    return runCatching {
        val input = JSONTokener(this)
        input.nextValue().takeIf { input.nextClean() == '\u0000' }
    }.getOrNull()
}

private fun String?.asConfigObject() = adConfigJsonValue() as? JSONObject

/**
 * Bill 内置渠道配置显式关闭追加和改道，线上完整配置省略策略节点时则由旧模型创建默认策略。
 * 仅为确认有效的线上广告配置补齐该节点，保留原有 2/3 缺省值；SDK 内置和非法配置不引入额外展示。
 */
private fun channelConfigJson(raw: String?): String? {
    val config = raw.asConfigObject() ?: return raw
    if (config.has("ad_strategies")) {
        val strategies = config.optJSONObject("ad_strategies") ?: return null
        // 这两个宿主字段不由 SDK 校验。显式下发的非法值应沿用上次配置，避免误用缺省间隔开启追加广告。
        for (key in listOf("app_open_after_interstitial", "fullscreen_native_after_interstitial")) {
            if (strategies.has(key) && strategies.optString(key).trim().toIntOrNull() == null) return null
        }
        return raw
    }
    val formats = listOf("app_open", "interstitial", "rewarded", "native", "banner").filter(config::has)
    if (formats.isEmpty() || formats.any { config.optJSONObject(it) == null }) return raw
    return config.put("ad_strategies", JSONObject()).toString()
}

/** 两个渠道独立兜底。沿用旧开关的精确匹配规则，未配置或值非法时禁止投放。 */
internal fun slotSwitchJson(raw: String?): String {
    val root = raw.asConfigObject() ?: return "{}"
    return JSONObject().apply {
        for (name in listOf("organic", "paid")) {
            val group = root.optJSONObject(name) ?: continue
            // SDK 还接受忽略大小写、首尾带空格的字符串，旧 Core 会把这些值视作无效。
            val positions = group.keys()
            while (positions.hasNext()) {
                val position = positions.next()
                if (position.isBlank() || group.opt(position)?.toString() !in validSwitches) positions.remove()
            }
            put(name, group)
        }
    }.toString()
}

private val validSwitches = setOf("0", "1", "true", "false")

/** 调试绕过只作用于当前配置副本，避免把临时许可写入远端快照。 */
internal fun AdConfig.withHostPolicy(
    effective: Boolean,
    fixed: Platform?,
    blockedToday: Boolean = false,
): AdConfig {
    // 停播优先于开发者开关，连同已启动的预加载一起停用。
    if (blockedToday) return copy(
        slotPolicy = SlotPolicy.Switch(defaultEnabled = false),
        blockedPlatforms = Platform.entries.toSet(),
    )
    val policy = if (effective) slotPolicy else SlotPolicy.AllowAll
    val blocked = if (fixed == null) blockedPlatforms else blockedPlatforms + Platform.entries.filter { it != fixed }
    return copy(slotPolicy = policy, blockedPlatforms = blocked)
}

/** 仅列出已接入的聚合平台。空 ID 不发请求，后续由在线配置补齐。 */
internal fun defaultAdConfig(): AdConfig {
    val units = buildMap {
        fun platform(
            platform: Platform,
            open: String,
            interstitial: String,
            rewarded: String,
            native: String,
            banner: String,
        ) {
            fun add(format: AdFormat, id: String) {
                if (id.isNotBlank()) put(Placement(platform, format), listOf(id))
            }
            add(AdFormat.OPEN, open)
            add(AdFormat.INTERSTITIAL, interstitial)
            add(AdFormat.REWARDED, rewarded)
            add(AdFormat.NATIVE, native)
            // 只支持 Google 和 TopOn 的横幅。
            if (platform != Platform.PANGLE) add(AdFormat.BANNER, banner)
        }
        platform(Platform.ADMOB, BuildConfig.ADMOB_SPLASH_ID, BuildConfig.ADMOB_INTERSTITIAL_ID,
            BuildConfig.ADMOB_REWARDED_ID, BuildConfig.ADMOB_NATIVE_ID, BuildConfig.ADMOB_BANNER_ID)
        platform(Platform.GAM, BuildConfig.GAM_SPLASH_ID, BuildConfig.GAM_INTERSTITIAL_ID,
            BuildConfig.GAM_REWARDED_ID, BuildConfig.GAM_NATIVE_ID, BuildConfig.GAM_BANNER_ID)
        platform(Platform.PANGLE, BuildConfig.PANGLE_SPLASH_ID, BuildConfig.PANGLE_INTERSTITIAL_ID,
            BuildConfig.PANGLE_REWARDED_ID, BuildConfig.PANGLE_NATIVE_ID, BuildConfig.PANGLE_BANNER_ID)
        platform(Platform.TOPON, BuildConfig.TOPON_SPLASH_ID, BuildConfig.TOPON_INTERSTITIAL_ID,
            BuildConfig.TOPON_REWARDED_ID, BuildConfig.TOPON_NATIVE_ID, BuildConfig.TOPON_BANNER_ID)
    }
    return AdConfig(
        // Google 两个平台和 UMP 共用 Manifest 的 APPLICATION_ID。
        credentials = mapOf(
            Platform.PANGLE to Credentials.forPangle(BuildConfig.PANGLE_APPLICATION_ID),
            Platform.TOPON to Credentials.forTopOn(BuildConfig.TOPON_APPLICATION_ID, BuildConfig.TOPON_APP_KEY),
        ),
        units = units,
        slotPolicy = SlotPolicy.Switch(defaultEnabled = false),
    )
}

private val fullscreenNativePositions = setOf(
    AdPositions.APP_OPEN, AdPositions.REWARD, AdPositions.EPISODE, AdPositions.FOR_YOU_SWIPE,
    AdPositions.CHECK_IN, AdPositions.PLAYBACK_BACK_HOME, AdPositions.UNINSTALL,
)

/** Native 同时承载原生条和全屏改道，事件和广告单元按原位置区分。 */
internal fun isFullscreenNativePosition(position: String) = position in fullscreenNativePositions

internal fun RemoteConfig.readRuntimeIds(): JSONObject? = runCatching {
    // snapshot.rawJson 对此键只返回 SDK 管理的字段，需从激活值读取 fullNativeId。
    readValue("adRuntimeIdConfigJson").asConfigObject()
}.getOrNull()

/** 只覆盖改道位置，禁止借用普通原生条 ID 或混用不同账号的单元。 */
internal fun AdConfig.withFullscreenUnits(raw: JSONObject?, cache: SharedPreferences? = null): AdConfig {
    val editor = cache?.edit()
    val ids = buildMap<Platform, List<String>> {
        fun register(platform: Platform, fallback: String, host: Credentials) {
            val account = if (platform.google) host else credentials[platform] ?: host
            val section = raw?.optJSONObject(platform.name.lowercase())
            // 兼容旧 Gson 模型接受的非 Google 数字 ID，Google 账号与单元只接受字符串。
            fun idText(value: Any?): String? = when (value) {
                is String -> value.trim()
                is Number -> if (platform.google) null else value.toString().takeIf { (it.toLongOrNull() ?: 0L) > 0 }
                else -> null
            }
            fun matches(value: Any?): Boolean {
                if (value == null || value == JSONObject.NULL) return true
                if (value !is JSONObject) return false
                fun matchesField(key: String, expected: String): Boolean {
                    if (value.isNull(key)) return true
                    val id = idText(value.opt(key)) ?: return false
                    return id.isBlank() || id == expected
                }
                return matchesField("applicationId", account.appId) && matchesField("application_id", account.appId) &&
                    (platform != Platform.TOPON ||
                        matchesField("appKey", account.appKey) && matchesField("app_key", account.appKey))
            }
            val valid = matches(section) && (!platform.google ||
                (matches(raw?.opt("googleMobileAds")) && matches(raw?.opt("google_mobile_ads"))))
            val remote = if (valid) {
                sequenceOf("fullNativeId", "full_native_id").mapNotNull { idText(section?.opt(it)) }
                    .firstOrNull { it.isNotEmpty() }
            } else null
            // 仅保存通过账号校验的单元。远端缺项或格式损坏时复用同一账号的上次有效值。
            val cacheKey = platform.name + "." + cacheHash(account.appId + "\n" + account.appKey)
            val cached = cache?.getString(cacheKey, null)?.takeIf(String::isNotBlank)
            if (remote != null && remote != cached) editor?.putString(cacheKey, remote)
            // 显式空列表会阻止 SDK 对该平台回退到普通 nativeId。
            val unit = remote ?: cached ?: fallback.takeIf { host == account && it.isNotBlank() }
            put(platform, listOfNotNull(unit))
        }
        val google = Credentials.forGoogle(BuildConfig.ADMOB_APPLICATION_ID)
        register(Platform.ADMOB, BuildConfig.ADMOB_FULL_NATIVE_ID, google)
        register(Platform.GAM, BuildConfig.GAM_FULL_NATIVE_ID, google)
        register(Platform.PANGLE, BuildConfig.PANGLE_FULL_NATIVE_ID, Credentials.forPangle(BuildConfig.PANGLE_APPLICATION_ID))
        register(Platform.TOPON, BuildConfig.TOPON_FULL_NATIVE_ID,
            Credentials.forTopOn(BuildConfig.TOPON_APPLICATION_ID, BuildConfig.TOPON_APP_KEY))
    }
    editor?.apply()
    return copy(slotOverrides = slotOverrides + fullscreenNativePositions.associate { Slot(AdFormat.NATIVE, it) to ids })
}
