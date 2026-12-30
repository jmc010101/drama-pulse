package com.kineticafeel.shortdrama.ad

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ShortDramaApp
import com.kineticafeel.shortdrama.ad.renderer.RemaxAdRenderers
import com.kineticafeel.shortdrama.ui.components.AdBarFormat
import com.remax.ads.AdConfig
import com.remax.ads.AdErrorReason
import com.remax.ads.AdFailure
import com.remax.ads.AdFormat
import com.remax.ads.AdPriceQuote
import com.remax.ads.AdTarget
import com.remax.ads.BannerSize
import com.remax.ads.Credentials
import com.remax.ads.Event
import com.remax.ads.Money
import com.remax.ads.Placement
import com.remax.ads.Platform
import com.remax.ads.Preloading
import com.remax.ads.ReMax
import com.remax.ads.ShowResult
import com.remax.ads.Slot
import com.remax.ads.TestDevices
import com.remax.ads.spi.AdAdapter
import com.remax.ads.spi.AdCallbacks
import com.remax.ads.spi.AdPool
import com.remax.ads.spi.LoadSpec
import com.remax.ads.spi.PlatformLoadTiming
import com.remax.ads.spi.Presentation
import com.remax.ads.spi.ReadyAd
import com.remax.config.remote.ConfigSource
import com.remax.config.remote.RemoteConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** 走装包后的 ReMax 库存、容器和事件链路。测试素材、频控和上报与业务实例隔离。 */
class RemaxIntegrationDeviceTest {
    /** 使用真实的配置解析与缓存，隔离测试数据，避免改写应用的频控和渠道配置。 */
    private fun isolatedContext() = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getApplicationContext() = this
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("test.$name", mode)
    }

    @Test
    fun installedSdkHonorsPauseAcrossConfigurationChanges() {
        assertEquals("1.0.1-rc01", ReMax.VERSION)
        runBlocking(Dispatchers.Main) {
            withTimeout(5_000L) {
                val placement = Placement(Platform.TOPON, AdFormat.INTERSTITIAL)
                val config = AdConfig(units = mapOf(placement to listOf("before_pause")))
                val ads = ReMax.initialize(isolatedContext(), config, adapters = listOf(LocalAdapter))
                val slot = ads.interstitial("pause")
                try {
                    slot.awaitReady().getOrThrow()
                    assertTrue(slot.isReady())
                    ads.setPaused(true)
                    ads.applyConfig(config.copy(units = mapOf(placement to listOf("after_pause"))))
                    assertFalse(slot.isReady())
                    val failure = slot.awaitReady().exceptionOrNull() as AdFailure
                    assertEquals(AdErrorReason.ADS_PAUSED, failure.reason)
                    ads.setPaused(false)
                    slot.awaitReady().getOrThrow()
                    assertTrue(slot.isReady())
                    assertEquals("after_pause", ads.resolveUnits("pause", AdFormat.INTERSTITIAL).single().id)
                } finally {
                    ads.applyConfig(AdConfig())
                }
            }
        }
    }

    @Test
    fun migratedFrequencyIsVisibleToTheSdkOnlyOnce() {
        // 每次测试使用独立文件，避免 SDK 进程缓存或真实的用户频控影响断言。
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "test.frequency.${UUID.randomUUID()}."
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext() = this
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences(prefix + name, mode)
        }
        val today = LocalDate.now()
        fun seed(key: String, shows: Int, date: LocalDate = today) {
            context.getSharedPreferences("ad_config_$key", Context.MODE_PRIVATE).edit()
                .putString("last_date", date.toString()).putInt("daily_show_count", shows)
                .putInt("daily_click_count", 1).putLong("last_show_time", 1234L).apply()
        }
        val names = listOf("Total_Native", "Total_FullNative", "TopOn_Native", "TopOn_FullNative")
        try {
            seed("Total_Native", 5)
            seed("Total_FullNative", 3)
            seed("TopOn_Native", 2)
            seed("TopOn_FullNative", 1, today.minusDays(1))
            migrateAdFrequency(context)
            seed("Total_Native", 99)
            migrateAdFrequency(context)
            // 直接通过 ReMax 的查询接口验证总计及平台计数，昨日的点击不占今天额度。
            val config = AdConfig(units = mapOf(Placement(Platform.TOPON, AdFormat.NATIVE) to listOf("test")))
            runBlocking(Dispatchers.Main) {
                val sdk = ReMax.initialize(context, config, adapters = listOf(LocalAdapter))
                val state = sdk.frequencyStatus(AdFormat.NATIVE)
                assertEquals(8, state.total.shows.used)
                assertEquals(2, state.total.clicks.used)
                val platform = state.platforms.getValue(Platform.TOPON).limits
                assertEquals(2, platform.shows.used)
                assertEquals(1, platform.clicks.used)
            }
            assertEquals(1234L, context.getSharedPreferences("remax.frequency", 0).getLong("Native.TopOn.last", 0))
        } finally {
            names.forEach { target.deleteSharedPreferences("${prefix}ad_config_$it") }
            target.deleteSharedPreferences("${prefix}remax.frequency")
        }
    }

    @Test
    fun remoteConfigPreservesChannelAndFallback() {
        val values = mutableMapOf(
            "ad_slot_switch" to """{"organic":{"INT_EPISODE":false,"INT_WATCH_ADS_EARN":true},"paid":{"INT_EPISODE":1}}""",
            "adConfigNaturalJson" to """{"ad_strategies":{"app_open_after_interstitial":0}}""",
            "adConfigPaidJson" to """{"ad_strategies":{"app_open_after_interstitial":5}}""",
            "adRuntimeIdConfigJson" to """{"admob":{"fullNativeId":"full","nativeId":"normal"}}""",
            "Ad_Load_Config" to """{"bid_load_timeout_ms":6200}""",
        )
        val source = AppAdConfigSource(ConfigSource { values[it] }) { true }
        val context = isolatedContext()
        val remote = RemoteConfig(context, defaultAdConfig(), false, source)
        runBlocking(Dispatchers.Main) {
            remote.start()
            assertTrue(remote.awaitInitialFetch())
            assertFalse(remote.config.value.slotPolicy.isAllowed(AdPositions.EPISODE))
            val ads = ReMax.initialize(context, remote.config, adapters = listOf(LocalAdapter))
            assertFalse(ads.configFlow.value.slotPolicy.isAllowed(AdPositions.EPISODE))
            assertTrue(ads.configFlow.value.slotPolicy.isAllowed(AdPositions.WATCH_ADS_EARN))
            val config = remote.config.value.withFullscreenUnits(remote.readRuntimeIds())
            val fullscreen = Slot(AdFormat.NATIVE, AdPositions.EPISODE)
            assertEquals(listOf("full"), config.slotOverrides.getValue(fullscreen)[Platform.ADMOB])
            assertEquals(listOf("normal"), config.units[Placement(Platform.ADMOB, AdFormat.NATIVE)])
            assertEquals(0, remote.snapshot.value.adConfigInt("ad_strategies.app_open_after_interstitial"))
            // 归因切换后，位置开关和业务策略必须取自同一付费渠道。
            remote.apply(true)
            assertTrue(remote.snapshot.value.paid)
            assertEquals(remote.config.value, remote.snapshot.value.config)
            assertTrue(remote.config.value.slotPolicy.isAllowed(AdPositions.EPISODE))
            withTimeout(2_000L) { ads.configFlow.first { it.slotPolicy.isAllowed(AdPositions.EPISODE) } }
            assertFalse(ads.configFlow.value.slotPolicy.isAllowed(AdPositions.WATCH_ADS_EARN))
            assertEquals(5, remote.snapshot.value.adConfigInt("ad_strategies.app_open_after_interstitial"))
            assertEquals(6200L, bidTimeoutMillis(remote.readValue("Ad_Load_Config")))
            // 策略可恢复上次有效值，广告位许可损坏则必须立即关闭。
            values["adConfigPaidJson"] = """{"ad_strategies":{"app_open_after_interstitial":"bad"}}"""
            assertTrue(remote.refresh())
            assertEquals(5, remote.snapshot.value.adConfigInt("ad_strategies.app_open_after_interstitial"))
            values["adConfigPaidJson"] = "{"
            values["ad_slot_switch"] = "{"
            assertTrue(remote.refresh())
            assertEquals(5, remote.snapshot.value.adConfigInt("ad_strategies.app_open_after_interstitial"))
            assertFalse(remote.config.value.slotPolicy.isAllowed(AdPositions.EPISODE))
            withTimeout(2_000L) { ads.configFlow.first { !it.slotPolicy.isAllowed(AdPositions.EPISODE) } }
        }
    }

    @Test
    fun officialPoolReportsFirstFillFromSdkDiagnostics() {
        // diagnosticSink 是进程全局回调。先等 Application 完成注册，避免在开始和首填之间被覆盖。
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ShortDramaApp
        runBlocking(Dispatchers.IO) { assertTrue(app.awaitAdsInitialized()) }
        runBlocking(Dispatchers.Main) {
            val adapter = object : AdAdapter by LocalAdapter {
                override val platform = Platform.ADMOB
                override val supportsPreloading = true
                override fun openPool(
                    spec: LoadSpec, capacity: Int, onExhausted: () -> Unit, onLoadResult: (Boolean) -> Unit,
                ): AdPool {
                    onLoadResult(true)
                    return object : AdPool {
                        override fun ready() = true
                        override suspend fun take(): ReadyAd? = null
                        override fun stop() = Unit
                    }
                }
            }
            val filled = CompletableDeferred<Map<String, Any>>()
            val original = ReMax.diagnosticSink
            val placement = Placement(Platform.ADMOB, AdFormat.INTERSTITIAL)
            val config = AdConfig(
                units = mapOf(placement to listOf("test_pool_unit")),
                preload = mapOf(placement to Preloading(true)),
            )
            val ads = ReMax.initialize(isolatedContext(), config, adapters = listOf(adapter))
            try {
                ReMax.diagnosticSink = RemaxInventoryEvents(sink = { name, fields ->
                    if (name == Event.LOADED.wire && fields["ad_unit_name"] == "test_pool_unit") filled.complete(fields)
                })
                ads.interstitial("test_pool").load()
                val event = withTimeout(5_000L) { filled.await() }
                assertEquals("Admob", event["ad_platform"])
                assertEquals("Interstitial", event["ad_format"])
                assertEquals(true, event["Is_Preloading"])
                assertTrue("pool_id" in event)
            } finally {
                ads.applyConfig(AdConfig())
                ReMax.diagnosticSink = original
            }
        }
    }

    @Test
    fun mountedAdsAndWinningBidSettleOnce() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var host: ComponentActivity
            scenario.onActivity { host = it }
            runBlocking(Dispatchers.Main) {
                withTimeout(15_000L) { verifyIntegration(host) }
            }
        }
    }

    private suspend fun verifyIntegration(host: ComponentActivity) = coroutineScope {
        // 先读合并后的真实 Manifest，再为测试实例显式注入本地素材，不向平台请求广告。
        assertEquals(
            setOf(Platform.ADMOB, Platform.GAM, Platform.PANGLE, Platform.TOPON),
            ReMax.discoverAdapters(host).map { it.platform }.toSet(),
        )
        val context = isolatedContext()
        val closed = CompletableDeferred<Unit>()
        val positions = mutableListOf<String>()
        val impressions = mutableListOf<String>()
        val refresh = mutableListOf<Map<String, Any>>()
        val formats = mutableListOf<Pair<Any?, Any?>>()
        val settledFormats = mutableListOf<String>()
        val revenue = mutableListOf<Double>()
        val ledger = mutableListOf<Double>()
        val events = RemaxAdEvents(
            targets = RemaxAdTargets(context.getSharedPreferences("targets", 0), { null }, {}),
            onAdRevenue = { ledger.add(it.revenue.value) },
            reportRevenue = {
                revenue.add(it.revenue.value)
                settledFormats.add(it.adFormat)
            },
            report = { name, fields ->
                if (name == Event.POSITION.wire) positions.add(fields["session_id"] as String)
                if (name == Event.CLOSE.wire) closed.complete(Unit)
            },
            reportByName = { _, name, fields ->
                if (name == Event.IMPRESSION.wire) {
                    impressions.add(fields["session_id"] as String)
                    if (fields["show_trigger"] == "platform_refresh") refresh.add(fields)
                    formats.add(fields["ad_format"] to fields["actual_ad_format"])
                }
            },
            history = AdInteractions(),
        )
        val config = AdConfig(units = AdFormat.entries.associate {
            Placement(Platform.TOPON, it) to listOf("test_${it.name}")
        })
        val ads = ReMax.initialize(context, config, events, adapters = listOf(LocalAdapter))
        // 用只读事件流核验 EventSink。两种原生布局、四种横幅、一次平台刷新和一次全屏。
        val observed = async(start = CoroutineStart.UNDISPATCHED) {
            ads.events.filter { it.type == Event.IMPRESSION }
                .map { it.attributes["session_id"] as String }.take(8).toList()
        }
        val container = FrameLayout(host)
        host.setContentView(container)
        val sessions = mutableListOf<String>()
        try {
            // 真实布局的 Button 类型、媒体区和 logo 区需要与适配器约定一致。
            for (renderer in listOf(RemaxAdRenderers.compact, RemaxAdRenderers.fullscreen)) {
                val slot = ads.native("test_native")
                slot.awaitReady().getOrThrow()
                val result = slot.show(AdTarget.Native(host, container, renderer)) as ShowResult.Submitted
                sessions.add(result.sessionId)
                assertEquals("test", container.findViewById<TextView>(R.id.tv_ad_title).text.toString())
                assertEquals(renderer == RemaxAdRenderers.fullscreen, container.findViewById<View>(R.id.fl_ad_media) != null)
                ads.release(container)
                assertEquals(0, container.childCount)
            }
            for (format in AdBarFormat.entries) {
                val size = format.bannerSize(336) ?: continue
                val slot = ads.banner("test_banner", size)
                slot.awaitReady().getOrThrow()
                val result = slot.show(AdTarget.Banner(host, container)) as ShowResult.Submitted
                sessions.add(result.sessionId)
                assertEquals(size, container.getChildAt(0).tag)
                ads.release(container)
                assertEquals(0, container.childCount)
            }

            // 插屏报价较高。选优不消耗落选开屏，重复曝光回调也只能结算一次。
            val open = ads.appOpen("test_open")
            val slots = listOf(open, ads.interstitial("test_open"))
            slots.forEach { it.awaitReady().getOrThrow() }
            val winner = ads.peekBids(slots).first()
            assertEquals(AdFormat.INTERSTITIAL, winner.format)
            val result = awaitFullscreenDisplay() { listener ->
                trackAdRequest("test_open", AdFormat.OPEN) {
                    ads.show(slots, AdTarget.Fullscreen(host), listener).also {
                        sessions.add((it as ShowResult.Submitted).sessionId)
                    }
                }
            }
            assertTrue(result is AdResult.Success)
            assertTrue(open.isReady())
            // EventSink 为后台单消费者，最后的关闭事件到达后核对此前各会话及两条收益通道。
            closed.await()
            val refreshed = refresh.single()
            assertEquals(sessions[2], refreshed["banner_session_id"])
            assertFalse("request_id" in refreshed)
            val refreshId = refreshed["session_id"] as String
            assertFalse(refreshId in sessions)
            val allSessions = sessions.toMutableList().apply { add(3, refreshId) }
            assertEquals(allSessions, observed.await())
            assertEquals(allSessions, positions)
            assertEquals(allSessions, impressions)
            assertEquals("Splash" to "Interstitial", formats.last())
            assertEquals("Interstitial", settledFormats.last())
            assertEquals(allSessions.map { if (it == refreshId) 0.003 else 0.002 }, revenue)
            assertEquals(revenue, ledger)
        } finally {
            ads.release(container)
            ads.applyConfig(AdConfig())
        }
    }

    @Test
    fun latePaidCallbackIsReconciledWithoutPayingTheSameImpressionTwice() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ShortDramaApp
        runBlocking(Dispatchers.IO) { assertTrue(app.awaitAdsInitialized()) }
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var host: ComponentActivity
            scenario.onActivity { host = it }
            runBlocking(Dispatchers.Main) {
                withTimeout(8_000L) {
                    val context = isolatedContext()
                    val closed = CompletableDeferred<Map<String, Any>>()
                    val sdkImpression = CompletableDeferred<Map<String, Any>>()
                    var rewards = 0
                    val thinking = mutableListOf<Pair<String, Map<String, Any>>>()
                    val platform = mutableListOf<Double>()
                    val hostRevenue = mutableListOf<Double>()
                    val events = RemaxAdEvents(
                        targets = RemaxAdTargets(context.getSharedPreferences("targets", 0), { null }, {}),
                        onAdRevenue = { hostRevenue.add(it.revenue.value) },
                        reportRevenue = { platform.add(it.revenue.value) },
                        report = { name, fields ->
                            if (name == Event.REWARD.wire) rewards++
                            if (name == Event.CLOSE.wire) closed.complete(fields)
                        },
                        reportByName = { _, name, fields ->
                            if (name == "ad_sdk_impression") sdkImpression.complete(fields)
                            else thinking.add(name to fields)
                        },
                        history = AdInteractions(),
                    )
                    val placement = Placement(Platform.TOPON, AdFormat.REWARDED)
                    val config = AdConfig(units = mapOf(placement to listOf("test_late_paid")))
                    val ads = ReMax.initialize(context, config, events, adapters = listOf(LocalAdapter))
                    val previous = ReMax.diagnosticSink
                    try {
                        ReMax.diagnosticSink = RemaxInventoryEvents(events)
                        val slot = ads.rewarded("test_late_paid")
                        slot.awaitReady().getOrThrow()
                        var earned = 0
                        val result = awaitFullscreenDisplay(onRewardEarned = { earned++ }) { listener ->
                            slot.show(AdTarget.Fullscreen(host), listener)
                        }
                        assertTrue(result is AdResult.Success)
                        assertEquals(1, earned)
                        assertEquals(0.002, closed.await()["value"])
                        assertEquals(1, rewards)
                        assertEquals(listOf(0.001), platform)
                        assertEquals(platform, hostRevenue)
                        val original = thinking.single { it.first == Event.IMPRESSION.wire }.second
                        val adjusted = thinking.single { it.first == Event.REVENUE_ADJUSTED.wire }.second
                        assertEquals(original["session_id"], sdkImpression.await()["session_id"])
                        assertFalse("value" in sdkImpression.await())
                        assertEquals(original["session_id"], adjusted["session_id"])
                        assertEquals("timeout_impression_value", original["revenue_status"])
                        assertEquals(0.001, adjusted["previous_value"])
                        assertEquals(0.002, adjusted["value"])
                    } finally {
                        ReMax.diagnosticSink = previous
                        ads.applyConfig(AdConfig())
                    }
                }
            }
        }
    }

    @Test
    fun walletReceivesOneRewardWhenPlatformClosesBeforeReward() = withLocalHost { host ->
        val context = isolatedContext()
        val received = CompletableDeferred<Unit>()
        val order = CopyOnWriteArrayList<String>()
        val config = AdConfig(units = mapOf(
            Placement(Platform.TOPON, AdFormat.REWARDED) to listOf("test_reward_after_close"),
        ))
        val ads = ReMax.initialize(context, config, events = { name, _ ->
            if (name in setOf(Event.IMPRESSION.wire, Event.REWARD.wire, Event.CLOSE.wire)) order.add(name)
            if (name == Event.REWARD.wire) received.complete(Unit)
        }, adapters = listOf(LocalAdapter))
        try {
            val slot = ads.rewarded(AdPositions.COIN_DOUBLE)
            slot.awaitReady().getOrThrow()
            var rewards = 0
            val result = awaitFullscreenDisplay(onRewardEarned = { rewards++ }) {
                slot.show(AdTarget.Fullscreen(host), it)
            }
            assertTrue(result is AdResult.Success)
            assertEquals(1, rewards)
            received.await()
            assertEquals(listOf("ad_impression", "ad_close", "ad_reward_earned"), order.toList())
        } finally {
            ads.applyConfig(AdConfig())
        }
    }

    @Test
    fun nativeFollowUpPrecedesDelayedSettlementAndKeepsEachImpressionSeparate() = withLocalHost { host ->
        val context = isolatedContext()
        val nativePaid = CompletableDeferred<Unit>()
        val revenue = CopyOnWriteArrayList<Pair<String, Double>>()
        val impressions = CopyOnWriteArrayList<Any?>()
        val events = RemaxAdEvents(
            targets = RemaxAdTargets(context.getSharedPreferences("targets", 0), { null }, {}),
            onAdRevenue = {
                revenue.add(it.adFormat to it.revenue.value)
                if (it.adFormat == "FullNative") nativePaid.complete(Unit)
            },
            reportRevenue = {},
            report = { _, _ -> },
            reportByName = { _, name, fields ->
                if (name == Event.IMPRESSION.wire) impressions.add(fields["session_id"])
            },
            history = AdInteractions(),
        )
        val config = AdConfig(units = mapOf(
            Placement(Platform.TOPON, AdFormat.NATIVE) to listOf("test_native_delayed_paid"),
            Placement(Platform.TOPON, AdFormat.INTERSTITIAL) to listOf("test_follow_up"),
        ))
        val ads = ReMax.initialize(context, config, events, adapters = listOf(LocalAdapter))
        val inventory = RemaxInventoryEvents(events)
        val previous = ReMax.diagnosticSink
        val container = FrameLayout(host)
        host.setContentView(container)
        try {
            ReMax.diagnosticSink = inventory
            val native = ads.native(AdPositions.EPISODE)
            val interstitial = ads.interstitial(AdPositions.EPISODE)
            native.awaitReady().getOrThrow()
            interstitial.awaitReady().getOrThrow()
            val listener = FullscreenNativeListener()
            var follows = 0
            val started = SystemClock.elapsedRealtime()
            val result = listener.showAndAwait(inventory.platformImpressions, show = {
                native.show(AdTarget.Native(host, container, RemaxAdRenderers.fullscreen), listener)
            }) {
                follows++
                assertTrue(SystemClock.elapsedRealtime() - started >= 790L)
                assertFalse(nativePaid.isCompleted)
                val shown = awaitFullscreenDisplay { interstitial.show(AdTarget.Fullscreen(host), it) }
                assertTrue(shown is AdResult.Success)
                nativePaid.await()
                listener.closeByUser(container.childCount > 0)
            }
            assertTrue(result is AdResult.Success)
            assertEquals(1, follows)
            assertEquals(listOf("Interstitial" to 0.002, "FullNative" to 0.003), revenue.toList())
            assertEquals(2, impressions.size)
            assertEquals(2, impressions.filterNotNull().distinct().size)
        } finally {
            ads.release(container)
            ads.applyConfig(AdConfig())
            ReMax.diagnosticSink = previous
        }
    }

    private fun withLocalHost(block: suspend (ComponentActivity) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ShortDramaApp
        runBlocking(Dispatchers.IO) { assertTrue(app.awaitAdsInitialized()) }
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var host: ComponentActivity
            scenario.onActivity { host = it }
            runBlocking(Dispatchers.Main) { withTimeout(8_000L) { block(host) } }
        }
    }

    @Test
    fun releasingBoundNativeBeforePlatformImpressionStillRecordsTheUserClose() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var host: ComponentActivity
            scenario.onActivity { host = it }
            runBlocking(Dispatchers.Main) {
                withTimeout(8_000L) {
                    val context = isolatedContext()
                    val closed = CompletableDeferred<Map<String, Any>>()
                    val reports = java.util.concurrent.CopyOnWriteArrayList<String>()
                    val history = AdInteractions()
                    val events = RemaxAdEvents(
                        targets = RemaxAdTargets(context.getSharedPreferences("targets", 0), { null }, {}),
                        history = history,
                        onAdRevenue = { reports += "host" },
                        reportRevenue = { reports += "revenue" },
                        reportByName = { _, name, _ -> reports += name },
                        report = { name, fields ->
                            reports += name
                            if (name == Event.CLOSE.wire) closed.complete(fields)
                        },
                    )
                    val placement = Placement(Platform.TOPON, AdFormat.NATIVE)
                    val config = AdConfig(units = mapOf(placement to listOf("test_native_before_exposure")))
                    val ads = ReMax.initialize(context, config, events, adapters = listOf(LocalAdapter))
                    val container = FrameLayout(host)
                    host.setContentView(container)
                    try {
                        val slot = ads.native(AdPositions.EPISODE)
                        slot.awaitReady().getOrThrow()
                        val listener = FullscreenNativeListener()
                        val result = slot.show(AdTarget.Native(host, container, RemaxAdRenderers.fullscreen), listener)
                            as ShowResult.Submitted
                        assertTrue(listener.closeByUser(container.childCount > 0))
                        assertEquals(null, history.manualClose(result.sessionId))
                        ads.release(container)
                        val close = closed.await()
                        assertEquals(result.sessionId, close["session_id"])
                        assertEquals("FullNative", close["ad_format"])
                        assertEquals(0.0, close["value"])
                        assertEquals(listOf("ad_position", "ad_show_fail", "ad_close"),
                            reports.filterNot { it == Event.START.wire || it == Event.LOADED.wire })
                        assertEquals(null, history.manualClose(result.sessionId))
                    } finally {
                        ads.release(container)
                        ads.applyConfig(AdConfig())
                    }
                }
            }
        }
    }

    @Test
    fun failedHighBidFallsBackInOneSession() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var host: ComponentActivity
            scenario.onActivity { host = it }
            runBlocking(Dispatchers.Main) {
                withTimeout(15_000L) {
                    val positionEvents = mutableListOf<String>()
                    val settled = CompletableDeferred<Map<String, Any>>()
                    val ads = ReMax.initialize(
                        isolatedContext(),
                        AdConfig(units = mapOf(
                            Placement(Platform.TOPON, AdFormat.OPEN) to listOf("fallback"),
                            Placement(Platform.TOPON, AdFormat.INTERSTITIAL) to listOf("fail_before_impression"),
                        )),
                        events = { name, fields ->
                            if (name == Event.POSITION.wire) positionEvents.add(fields["session_id"] as String)
                            if (name == Event.IMPRESSION.wire) settled.complete(fields)
                        },
                        adapters = listOf(LocalAdapter),
                    )
                    try {
                        val slots = listOf(ads.appOpen("fallback"), ads.interstitial("fallback"))
                        slots.forEach { it.awaitReady().getOrThrow() }
                        assertEquals(AdFormat.INTERSTITIAL, ads.peekBids(slots).first().format)
                        val (result, actual) = observeMixedClose(ads.events) { submitted ->
                            awaitFullscreenDisplay(onSubmitted = submitted) { listener ->
                                ads.show(slots, AdTarget.Fullscreen(host), listener)
                            }
                        }
                        assertTrue(result is AdResult.Success)
                        assertEquals(AdFormat.OPEN, actual)
                        val fields = settled.await()
                        assertEquals("Splash", fields["ad_format"])
                        assertEquals(listOf(fields["session_id"]), positionEvents)
                    } finally {
                        ads.applyConfig(AdConfig())
                    }
                }
            }
        }
    }

    /** 只替代平台网络和素材，展示调度、生命周期、频控、曝光归并都由 ReMax 执行。 */
    private object LocalAdapter : AdAdapter {
        override val platform = Platform.TOPON
        override fun supportsFormat(format: AdFormat) = true
        override suspend fun initialize(context: Context, credentials: Credentials, testDevices: TestDevices) = Unit

        override suspend fun load(context: Context, spec: LoadSpec, timing: PlatformLoadTiming): ReadyAd {
            timing.onDispatch()
            timing.onResult()
            return object : ReadyAd {
                private var mounted: View? = null
                override fun readPriceQuote() = AdPriceQuote(if (spec.unit.format == AdFormat.INTERSTITIAL) 5.0 else 1.0)

                override fun present(target: Presentation, callbacks: AdCallbacks) {
                    if (spec.unit.id == "test_reward_after_close") {
                        callbacks.impression()
                        callbacks.paid(Money(0.002, "USD"))
                        callbacks.closed()
                        Handler(Looper.getMainLooper()).postDelayed({
                            repeat(2) { callbacks.rewarded("coin", 1) }
                        }, 100L)
                        return
                    }
                    if (spec.unit.id == "test_late_paid") {
                        // 首次估算、精度不可用、有效金额迟到、平台重复回调。
                        callbacks.impression(Money(0.001, "USD"))
                        callbacks.revenueUnavailable()
                        repeat(2) { callbacks.paid(Money(0.002, "USD")) }
                        repeat(2) { callbacks.rewarded("cash", 1) }
                        callbacks.closed()
                        return
                    }
                    if (spec.unit.id == "fail_before_impression") {
                        callbacks.failed("platform_error")
                        return
                    }
                    target.container?.let { container ->
                        val view = if (spec.unit.format == AdFormat.NATIVE) {
                            val layout = target.renderer.create(container.context)
                            requireNotNull(layout.logoContainer)
                            layout.title.text = "test"
                            layout.action.text = "test"
                            layout.root
                        } else {
                            View(container.context).apply { tag = spec.bannerSize }
                        }
                        mounted = view
                        container.addView(view)
                    }
                    if (spec.unit.id == "test_native_before_exposure") return
                    if (spec.unit.id == "test_native_delayed_paid") {
                        repeat(2) { callbacks.impression() }
                        Handler(Looper.getMainLooper()).postDelayed({
                            callbacks.paid(Money(0.003, "USD"))
                        }, 1_600L)
                        return
                    }
                    callbacks.impression()
                    callbacks.paid(Money(0.002, "USD"))
                    if (spec.bannerSize == BannerSize.Standard) {
                        callbacks.refreshLoaded()
                        callbacks.refreshedImpression()
                        callbacks.paid(Money(0.003, "USD"))
                    }
                    if (target.container == null) {
                        callbacks.impression()
                        callbacks.closed()
                    }
                }

                override fun detach() {
                    mounted?.let { (it.parent as? ViewGroup)?.removeView(it) }
                    mounted = null
                }
            }
        }
    }
}
