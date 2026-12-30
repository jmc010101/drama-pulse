package com.kineticafeel.shortdrama.ad

import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.ui.screens.withdraw.FakeSharedPreferences
import com.remax.ads.AdFormat
import com.remax.ads.Credentials
import com.remax.ads.Placement
import com.remax.ads.Platform
import com.remax.ads.Slot
import com.remax.ads.SlotPolicy
import com.remax.config.remote.ConfigSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 校验宿主默认值、临时开关和全屏原生的独立广告单元，避免影响普通原生条。 */
@OptIn(ExperimentalCoroutinesApi::class)
class RemaxAdsTest {
    private val base = defaultAdConfig()
    private val fullscreen = Slot(AdFormat.NATIVE, AdPositions.EPISODE)

    @Test
    fun defaultsOnlyRegisterSupportedUnitsAndDenyUnknownPositions() {
        // 只允许聚合平台使用对应的包内凭据，空单元不能占用加载配额。
        assertEquals(setOf(Platform.TOPON, Platform.PANGLE), base.credentials.keys)
        assertFalse(base.units.keys.any { it.platform == Platform.MAX })
        assertFalse(base.units.containsKey(Placement(Platform.PANGLE, AdFormat.BANNER)))
        assertTrue(base.units.values.flatten().none(String::isBlank))
        assertFalse(base.slotPolicy.isAllowed(AdPositions.APP_OPEN))
    }

    @Test
    fun fixedSourceAndDebugOverridesDoNotMutateOnlinePolicy() {
        // 广告位开关和固定来源互相独立，撤销调试后不保留临时许可。
        val first = base.withHostPolicy(effective = true, fixed = Platform.GAM)
        assertFalse(first.slotPolicy.isAllowed(AdPositions.APP_OPEN))
        assertFalse(first.slotPolicy.isAllowed(AdPositions.REWARD))
        assertEquals(Platform.entries.toSet() - Platform.GAM, first.blockedPlatforms)
        assertTrue(base.withHostPolicy(false, null).slotPolicy.isAllowed(AdPositions.REWARD))
        assertEquals(base, base.withHostPolicy(true, null))
        assertFalse(base.slotPolicy.isAllowed(AdPositions.APP_OPEN))
    }

    @Test
    fun dailyBlockTakesPrecedenceOverDebugAndCanExpire() {
        // 同时绕过远端、固定平台也不能越过当日停播，跨天后恢复宿主设置。
        val blocked = base.withHostPolicy(false, Platform.GAM, blockedToday = true)
        assertFalse(blocked.slotPolicy.isAllowed(AdPositions.APP_OPEN))
        assertEquals(Platform.entries.toSet(), blocked.blockedPlatforms)
        val restored = base.withHostPolicy(false, Platform.GAM, blockedToday = false)
        assertTrue(restored.slotPolicy.isAllowed(AdPositions.APP_OPEN))
        assertFalse(Platform.GAM in restored.blockedPlatforms)
    }

    @Test
    fun preloadWaitsForTheCurrentChannelAndAnEnabledPosition() = runTest {
        val positions = listOf(AdPositions.EPISODE, AdPositions.REWARD)
        val configs = MutableStateFlow(base.withHostPolicy(false, null))
        val applied = MutableStateFlow<Boolean?>(false)
        val paid = MutableStateFlow(true)
        val waiting = async { awaitPreloadPosition(positions, configs, applied, paid) }
        delay(1)
        assertFalse(waiting.isCompleted)
        configs.value = base
        applied.value = true
        delay(1)
        assertFalse(waiting.isCompleted)
        configs.value = base.copy(slotPolicy = SlotPolicy.Switch(mapOf(AdPositions.REWARD to true), false))
        assertEquals(AdPositions.REWARD, waiting.await())
    }

    @Test
    fun firstColdStartWaitsForRemoteThenHostAndSdkBeforeCheckingAppOpen() = runTest {
        val applied = MutableStateFlow<SlotPolicy?>(base.slotPolicy)
        val sdk = MutableStateFlow(base)
        val enabled = SlotPolicy.Switch(mapOf(AdPositions.APP_OPEN to true), false)
        val allowed = async {
            awaitColdStartAppOpenEnabled(applied, sdk) {
                delay(10_300)
                // Firebase 激活后，宿主仍在应用当前渠道，SDK 随后才接收新配置。
                applied.value = null
                true
            }
        }
        delay(10_400)
        assertFalse(allowed.isCompleted)
        applied.value = enabled
        delay(100)
        assertFalse(allowed.isCompleted)
        sdk.value = base.copy(slotPolicy = enabled)
        assertTrue(allowed.await())
        assertEquals(10_500L, testScheduler.currentTime)
    }

    @Test
    fun cachedAppOpenDecisionDoesNotWaitForNetwork() = runTest {
        for (enabled in listOf(true, false)) {
            val policy = SlotPolicy.Switch(mapOf(AdPositions.APP_OPEN to enabled), false)
            val sdk = MutableStateFlow(base.copy(slotPolicy = policy))
            val allowed = awaitColdStartAppOpenEnabled(MutableStateFlow(policy), sdk) {
                error("unexpected wait for a cached decision")
            }
            assertEquals(enabled, allowed)
        }
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun failedFetchAndMissingOrDisabledAppOpenEndTheWaitWithoutGrantingPermission() = runTest {
        for (result in listOf(null, base.slotPolicy, SlotPolicy.Switch(mapOf(AdPositions.APP_OPEN to false), false))) {
            val applied = MutableStateFlow<SlotPolicy?>(base.slotPolicy)
            val allowed = awaitColdStartAppOpenEnabled(applied, MutableStateFlow(base)) {
                delay(100)
                if (result != null) applied.value = result
                result != null
            }
            assertFalse(allowed)
        }
        assertEquals(300L, testScheduler.currentTime)
    }

    @Test
    fun fetchAndSdkApplicationShareOneDeadlineAndCannotUseStalePermission() = runTest {
        val applied = MutableStateFlow(base.slotPolicy)
        val allowed = awaitColdStartAppOpenEnabled(applied, MutableStateFlow(base)) {
            delay(10_300)
            applied.value = SlotPolicy.Switch(mapOf(AdPositions.APP_OPEN to true), false)
            true
        }
        assertFalse(allowed)
        assertEquals(30_000L, testScheduler.currentTime)
    }

    @Test
    fun unavailableRemoteCannotHoldSplashIndefinitely() = runTest {
        val allowed = awaitColdStartAppOpenEnabled(MutableStateFlow(base.slotPolicy), MutableStateFlow(base)) {
            awaitCancellation()
        }
        assertFalse(allowed)
        assertEquals(30_000L, testScheduler.currentTime)
    }

    @Test
    fun invalidSlotGroupClosesWithoutOverwritingOtherChannel() {
        // 配置缺失或损坏时显式覆盖历史许可，阻止下游恢复旧的可展示状态。
        assertEquals("{}", slotSwitchJson(null))
        assertEquals("{}", slotSwitchJson("{"))
        assertEquals("{}", slotSwitchJson("""{"organic":{"INT_EPISODE":1}} trailing"""))
        val parsed = JSONObject(slotSwitchJson("""{"organic":[],"paid":{"INT_EPISODE":1}}"""))
        assertFalse(parsed.has("organic"))
        assertEquals(1, parsed.getJSONObject("paid").getInt("INT_EPISODE"))
    }

    @Test
    fun onlyValidOnlineChannelsInheritTheLegacyStrategyConstructorDefaults() {
        var raw: String? = """{"rewarded":{"compete_with_interstitial":false}}"""
        val source = AppAdConfigSource(ConfigSource { raw })
        for (key in listOf("adConfigNaturalJson", "adConfigPaidJson")) {
            val value = JSONObject(requireNotNull(source.read(key)))
            assertEquals(0, value.getJSONObject("ad_strategies").length())
            assertFalse(value.getJSONObject("rewarded").getBoolean("compete_with_interstitial"))
        }
        assertEquals(raw, source.read("another_key"))
        raw = """{"ad_strategies":{"app_open_after_interstitial":0}}"""
        assertEquals(raw, source.read("adConfigNaturalJson"))
        for (invalid in listOf(null, "", " ", "{", "{}", """{"native":false}""", """{"native":{}} trailing""")) {
            raw = invalid
            assertEquals(invalid, source.read("adConfigPaidJson"))
        }
        raw = """{"ad_strategies":true}"""
        assertEquals(null, source.read("adConfigNaturalJson"))
    }

    @Test
    fun malformedIntervalsCannotTurnOnFollowUpsOrReplaceTheLastValidConfig() {
        var raw = ""
        val source = AppAdConfigSource(ConfigSource { raw })
        for (field in listOf("app_open_after_interstitial", "fullscreen_native_after_interstitial")) {
            for (invalid in listOf("\"bad\"", "null", "true", "1.5", "2147483648", "{}")) {
                raw = """{"ad_strategies":{"$field":$invalid}}"""
                assertEquals(null, source.read("adConfigPaidJson"))
            }
            for (valid in listOf("0", "-1", "\" 2 \"")) {
                raw = """{"ad_strategies":{"$field":$valid}}"""
                assertEquals(raw, source.read("adConfigNaturalJson"))
            }
        }
    }

    @Test
    fun slotSwitchKeepsLegacyValuesAndRejectsAmbiguousPermissions() {
        val raw = """{"organic":{
            "on":1,"off":"0","a":true,"b":false,"c":"true","d":"false",
            "upper":"TRUE","padded":" 1 ","blank":null," ":true,"unknown":2,"object":{}
        }}"""
        val group = JSONObject(slotSwitchJson(raw)).getJSONObject("organic")
        assertEquals(setOf("on", "off", "a", "b", "c", "d"), group.keys().asSequence().toSet())
        assertFalse(group.getBoolean("b"))
        assertEquals("0", group.getString("off"))
    }

    @Test
    fun reusesTheAppFetchAndTellsTheSdkAboutFailureWithoutLosingActivatedKeys() = runTest {
        var success = false
        val firebase = object : ConfigSource {
            override fun read(key: String) = when (key) {
                "ad_slot_switch" -> error("invalid data")
                "adConfigNaturalJson" -> "activated"
                else -> null
            }
            override suspend fun refresh() = error("must not start another fetch")
        }
        val source = AppAdConfigSource(firebase) { success }
        assertTrue(runCatching { source.refresh() }.isFailure)
        assertEquals("{}", source.read("ad_slot_switch"))
        assertEquals("activated", source.read("adConfigNaturalJson"))
        success = true
        source.refresh()
    }

    @Test
    fun fullscreenNativeKeepsSeparateUnitsForBothSpellings() {
        val config = base.withFullscreenUnits(
            JSONObject("""{"admob":{"full_native_id":"full"},"gam":{"fullNativeId":"gam-full"}}"""),
        )
        val overrides = config.slotOverrides.getValue(fullscreen)
        assertEquals(listOf("full"), overrides[Platform.ADMOB])
        assertEquals(listOf("gam-full"), overrides[Platform.GAM])
        // 首页及播放器继续使用原来的原生单元。
        assertEquals(base.units, config.units)
        assertFalse(config.slotOverrides.containsKey(Slot(AdFormat.NATIVE, AdPositions.MAIN_NATIVE)))
        assertFalse(config.slotOverrides.containsKey(Slot(AdFormat.NATIVE, AdPositions.PLAYER_NATIVE)))
    }

    @Test
    fun accountChangesNeverBorrowAnotherAccountsUnits() {
        val changed = base.copy(credentials = base.credentials + (Platform.TOPON to Credentials.forTopOn("other", "key")))
        val rejected = changed.withFullscreenUnits(
            JSONObject("""{"admob":{"application_id":"wrong","fullNativeId":"bad"},"topon":{"applicationId":"old","fullNativeId":"old-unit"}}"""),
        ).slotOverrides.getValue(fullscreen)
        // Google 身份固定，可退回包内值。已换账号的 TopOn 不能回退到包内旧 ID。
        assertEquals(listOf(BuildConfig.ADMOB_FULL_NATIVE_ID).filter(String::isNotBlank), rejected[Platform.ADMOB])
        assertEquals(emptyList<String>(), rejected[Platform.TOPON])
    }

    @Test
    fun invalidOwnerOrPartialUpdatesKeepTheLastVerifiedFullNativeUnit() {
        val cache = FakeSharedPreferences()
        fun unit(raw: String) = base.withFullscreenUnits(JSONObject(raw), cache)
            .slotOverrides.getValue(fullscreen).getValue(Platform.ADMOB)
        assertEquals(listOf("full"), unit("""{"admob":{"fullNativeId":" full "}}"""))
        assertEquals(listOf("full"), unit("""{"admob":{"nativeId":"normal"}}"""))
        assertEquals(listOf("full"), unit("""{"admob":{"fullNativeId":false}}"""))
        assertEquals(listOf("full"), unit("""{"googleMobileAds":false,"admob":{"fullNativeId":"bad"}}"""))
        assertEquals(listOf("full"), unit("""{"google_mobile_ads":{"application_id":"wrong"},"admob":{"fullNativeId":"bad"}}"""))
        assertEquals(listOf("updated"), unit("""{"admob":{"full_native_id":"updated"}}"""))
    }

    @Test
    fun accountKeyChangeCannotReuseThePreviousAccountsCachedUnit() {
        val cache = FakeSharedPreferences()
        fun units(key: String, ids: JSONObject? = null) = base.copy(
            credentials = base.credentials + (Platform.TOPON to Credentials.forTopOn("publisher", key)),
        ).withFullscreenUnits(ids, cache).slotOverrides.getValue(fullscreen).getValue(Platform.TOPON)
        val ids = JSONObject("""{"topon":{"applicationId":"publisher","app_key":"A","fullNativeId":"full"}}""")
        assertEquals(listOf("full"), units("A", ids))
        assertEquals(emptyList<String>(), units("B", ids))
        assertEquals(emptyList<String>(), units("B"))
        assertEquals(listOf("full"), units("A"))
    }

    @Test
    fun nonGoogleNumericIdentifiersStillMatchTheirPublisher() {
        val pangle = base.copy(credentials = mapOf(Platform.PANGLE to Credentials.forPangle("123")))
        fun units(id: String) = pangle.withFullscreenUnits(
            JSONObject("""{"pangle":{"application_id":123,"full_native_id":$id}}"""),
        ).slotOverrides.getValue(fullscreen).getValue(Platform.PANGLE)
        assertEquals(listOf("456"), units("456"))
        val fallback = pangle.withFullscreenUnits(null).slotOverrides.getValue(fullscreen).getValue(Platform.PANGLE)
        for (invalid in listOf("-1", "0", "1.5", "null", "false")) {
            assertEquals(fallback, units(invalid))
        }
    }
}
