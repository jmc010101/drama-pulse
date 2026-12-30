package com.kineticafeel.shortdrama.ad

import android.app.Application
import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.kineticafeel.shortdrama.config.RemoteConfigCenter
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.remax.ads.AdConfig
import com.remax.ads.EventSink
import com.remax.ads.Platform
import com.remax.ads.ReMax
import com.remax.ads.SlotPolicy
import com.remax.config.remote.FirebaseSource
import com.remax.config.remote.RemoteConfig
import com.remax.config.remote.RemoteSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.corekit.core.controller.ChannelUserController.UserChannelType
import net.corekit.core.ext.DataStoreStringDelegate
import net.corekit.core.log.CoreLogger
import java.time.Duration
import java.time.ZonedDateTime

/** Application 独占实例。AppInitializer 串行初始化，之后仅主线程更新生效配置和操作广告库存。 */
internal object RemaxAds {
    @Volatile
    var instance: ReMax? = null
        private set

    lateinit var inventory: RemaxInventoryEvents
        private set

    @Volatile
    private var remote: RemoteConfig? = null
    private var preloadScope: CoroutineScope? = null

    @Volatile
    private var clickProtection: RemaxClickProtection? = null
    val isBlocked: Boolean get() = clickProtection?.isBlocked == true

    // 只发布已交给 SDK 的同一版快照，避免渠道切换时拼接两份策略。
    private val _appliedSnapshot = MutableStateFlow<RemoteSnapshot?>(null)
    val appliedSnapshot = _appliedSnapshot.asStateFlow()
    val snapshot: RemoteSnapshot? get() = appliedSnapshot.value

    // 位置缺失时保持关闭。配置源完成本地读取后才允许容器发起首次请求。
    private val _config = MutableStateFlow(AdConfig(slotPolicy = SlotPolicy.Switch(defaultEnabled = false)))
    private val config = _config.asStateFlow()
    private var slotSwitchEffective = true
    private var fixedPlatform: Platform? = null
    val isFixedSource: Boolean get() = fixedPlatform != null
    private var resolved = _config.value

    /** 独立的广告策略键沿用同源解密，读取异常交给各自的默认值处理。 */
    fun readValue(key: String): String? = runCatching { remote?.readValue(key) }.getOrNull()

    /** 归因切换至新渠道而配置尚未切换时，不借用旧渠道的广告位许可。 */
    fun isPositionEnabled(position: String): Boolean =
        snapshot?.let { it.paid == isPaid() && it.config.slotPolicy.isAllowed(position) } == true

    private fun isPaid() = DramaContentChannelController.currentChannel() == UserChannelType.PAID

    /** 只在冷启动开屏前等待，保留平台并行初始化及热启动只用缓存的行为。 */
    suspend fun awaitColdStartAppOpenEnabled(context: Context): Boolean {
        if (isBlocked || !InterstitialAdDebugSwitches.isAppOpenEnabled(context)) return false
        if (!slotSwitchEffective) return true
        val settings = remote ?: return false
        val ads = instance ?: return false
        val applied = combine(
            settings.snapshot, appliedSnapshot, DramaContentChannelController.channel,
        ) { latest, host, channel ->
            // 首次拉取完成时，宿主可能还没发布新快照，归因也可能刚切换渠道。
            latest.config.slotPolicy.takeIf { latest == host && latest.paid == (channel == UserChannelType.PAID) }
        }
        return awaitColdStartAppOpenEnabled(applied, ads.configFlow, settings::awaitInitialFetch)
    }

    /** SDK 后台事件队列串行传入真实点击，按点击时生效的渠道执行防护。 */
    fun onAdClick(fields: Map<String, Any>) {
        clickProtection?.click(fields, isPaid())
    }

    /** 停播后若进程跨天存活，按本地日期重新应用最新的远端和开发开关。 */
    private fun pauseUntilTomorrow(scope: CoroutineScope) {
        scope.launch(Dispatchers.Main.immediate) {
            publishConfig()
            while (isBlocked) {
                val now = ZonedDateTime.now()
                val tomorrow = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                // 协程计时不包含深度睡眠。跨夜后重新进入前台也要检查一次，不能再等剩余时长。
                withTimeoutOrNull(Duration.between(now, tomorrow).toMillis().coerceAtLeast(1_000L)) {
                    ProcessLifecycleOwner.get().lifecycle.currentStateFlow.first {
                        it.isAtLeast(Lifecycle.State.STARTED) && !isBlocked
                    }
                }
            }
            publishConfig()
        }
    }

    /** 先在后台恢复配置，再把同一个 StateFlow 交给 SDK 和 Compose，生命周期与主进程一致。 */
    suspend fun initialize(application: Application, scope: CoroutineScope, events: EventSink) {
        val source = AppAdConfigSource(FirebaseSource(application))
        val settings = RemoteConfig(application, defaultAdConfig(), isPaid(), source)
        settings.start()
        val fullscreenIds = application.getSharedPreferences("remax.full_native", Context.MODE_PRIVATE)
        val effective = InterstitialAdDebugSwitches.isAdSlotSwitchEffective(application)
        val platform = AdSourceController.getCurrentSource().platform
        // 首次生成广告配置前读取升级前的当日停播状态，避免启动预加载抢先发出请求。
        val protection = withContext(Dispatchers.IO) {
            migrateAdFrequency(application)
            RemaxClickProtection(application) { pauseUntilTomorrow(scope) }
        }
        // 迁移期间在线配置可能已完成激活，平台预初始化应尽量使用当前账号。
        val initialSnapshot = settings.snapshot.value
        val initial = initialSnapshot.config.withFullscreenUnits(settings.readRuntimeIds(), fullscreenIds)
        withContext(Dispatchers.Main.immediate) {
            resolved = initial
            slotSwitchEffective = effective
            fixedPlatform = platform
            clickProtection = protection
            // 同一主线程任务完成初始化和发布，失败时恢复默认关闭状态，允许宿主下次重试。
            publishConfig()
            val ads = try {
                ReMax.initialize(application, config, events)
            } catch (error: Exception) {
                resolved = AdConfig(slotPolicy = SlotPolicy.Switch(defaultEnabled = false))
                _config.value = resolved
                throw error
            }
            // 补齐池事件、过期和独立平台曝光信号。业务曝光与收益只来自 EventSink。
            inventory = RemaxInventoryEvents(events)
            ReMax.diagnosticSink = inventory
            remote = settings
            preloadScope = scope
            instance = ads
            _appliedSnapshot.value = initialSnapshot
            if (isBlocked) pauseUntilTomorrow(scope)
            scope.launch {
                // remote.snapshot 将策略、渠道和 AdConfig 绑定在一起。只改了 fullNativeId 时也需重新解析。
                settings.snapshot.combine(activations(settings, inventory)) { current, _ ->
                    val updated = try {
                        current.config.withFullscreenUnits(settings.readRuntimeIds(), fullscreenIds)
                    } catch (error: Exception) {
                        CoreLogger.w("ReMax 读取全屏原生配置失败，继续使用当前渠道配置和包内单元", error)
                        current.config.withFullscreenUnits(null)
                    }
                    current to updated
                }.collect { (current, updated) ->
                    withContext(Dispatchers.Main.immediate) {
                        resolved = updated
                        publishConfig()
                        _appliedSnapshot.value = current
                    }
                }
            }
            scope.launch {
                // StateFlow 会重放当前渠道，覆盖 start 期间刚完成归因的情况。
                DramaContentChannelController.channel.collect { channel ->
                    val paid = channel == UserChannelType.PAID
                    if (settings.snapshot.value.paid != paid) {
                        try {
                            settings.apply(paid)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            CoreLogger.w("ReMax 切换渠道失败，暂停使用旧渠道广告位", error)
                        }
                    }
                }
            }
        }
    }

    /** 首次 fetch 由应用统一发起，SDK 超时后若激活成功则重新应用一次。 */
    private fun activations(settings: RemoteConfig, inventory: RemaxInventoryEvents) = flow {
        emit(Unit)
        val fetched = settings.awaitInitialFetch()
        RemoteConfigCenter.awaitReady()
        val succeeded = RemoteConfigCenter.fetchSucceeded
        if (!fetched && succeeded) {
            try {
                settings.refresh()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                CoreLogger.w("ReMax 应用已激活配置失败，沿用现有配置", error)
            }
        }
        reportTargetingFetch(settings, succeeded)
        inventory.reportInitialDisabledPools(settings.snapshot.value.config)
        // 只改 fullNativeId 时 SDK 的 snapshot 可能相等，仍需解析宿主单元。
        emit(Unit)
    }

    /** 插屏按广告单元共享库存，只需从一个已开启的实际入口预热，避免使用虚构的归因位置。 */
    fun preloadInterstitial(context: Context) {
        val positions = listOf(
            AdPositions.EPISODE, AdPositions.REWARD, AdPositions.FOR_YOU_SWIPE, AdPositions.CHECK_IN,
            AdPositions.PLAYBACK_BACK_HOME, AdPositions.WATCH_ADS_EARN,
        )
        preload(positions.filter { InterstitialAdDebugSwitches.isPositionEnabled(context, it) }) { interstitial(it).load() }
    }

    fun preloadRewarded(positions: List<String>) {
        preload(positions) { rewarded(it).load() }
    }

    // 首次激活前可能没有任何可用位置。两种形态独立等待 SDK 实际应用的配置，避免提前请求或漏预热。
    private fun preload(positions: List<String>, load: ReMax.(String) -> Unit) {
        if (positions.isEmpty()) return
        val ads = instance ?: return
        preloadScope?.launch(Dispatchers.Main.immediate) {
            val position = awaitPreloadPosition(
                positions, ads.configFlow, appliedSnapshot.map { it?.paid },
                DramaContentChannelController.channel.map { it == UserChannelType.PAID },
            )
            ads.load(position)
        }
    }

    /** 开发工具切换后立即让新请求和现有容器使用同一份开关。 */
    fun setSlotSwitchEffective(effective: Boolean) {
        slotSwitchEffective = effective
        publishConfig()
    }

    /** 开发工具仅限制允许的平台，不修改线上广告单元、频控或凭据。 */
    fun changeFixedPlatform(platform: Platform?) {
        fixedPlatform = platform
        publishConfig()
    }

    private fun publishConfig() {
        val paused = isBlocked
        // 暂停独立于远端配置，SDK 会撤销在途加载、竞价重试及预加载池。宿主同步收起广告条。
        if (paused) instance?.setPaused(true)
        _config.value = resolved.withHostPolicy(slotSwitchEffective, fixedPlatform, paused)
        if (!paused) instance?.setPaused(false)
    }
}

/** 复用 SDK 的首次拉取。配置等待沿用 Bill 的 30s 上限，展示入口仍会复核所有开关。 */
internal suspend fun awaitColdStartAppOpenEnabled(
    applied: Flow<SlotPolicy?>,
    sdk: Flow<AdConfig>,
    awaitInitialFetch: suspend () -> Boolean,
): Boolean = withTimeoutOrNull(30_000L) {
    val position = AdPositions.APP_OPEN
    val cached = applied.filterNotNull().first()
    if (cached.isExplicitlyDisabled(position)) return@withTimeoutOrNull false
    if (!cached.isAllowed(position) && !awaitInitialFetch()) return@withTimeoutOrNull false

    // ReMax 异步消费宿主配置。明确关闭或首次拉取后仍缺失时直接结束，不等到超时。
    applied.combine(sdk) { policy, config ->
        when {
            policy == null -> null
            !policy.isAllowed(position) -> false
            config.slotPolicy.isAllowed(position) -> true
            else -> null
        }
    }.filterNotNull().first()
} ?: false

/** 首次归因可能先于 SDK 的渠道切换返回，不能按上一渠道的许可和单元发出预热。 */
internal suspend fun awaitPreloadPosition(
    positions: List<String>,
    config: Flow<AdConfig>,
    appliedPaid: Flow<Boolean?>,
    currentPaid: Flow<Boolean>,
): String = combine(config, appliedPaid, currentPaid) { value, applied, current ->
    if (applied == current) positions.firstOrNull(value.slotPolicy::isAllowed) else null
}.filterNotNull().first()

/** 开发工具保留旧版选择值和存储键，未知来源退回自动竞价。 */
internal object AdSourceController {
    enum class AdSource(val platform: Platform?) {
        BIDDING(null), ADMOB(Platform.ADMOB), GAM(Platform.GAM), PANGLE(Platform.PANGLE), TOPON(Platform.TOPON)
    }

    private var currentSource by DataStoreStringDelegate("ad_source_current", null)

    fun getCurrentSource(): AdSource {
        val name = currentSource
        return AdSource.entries.firstOrNull { it.name == name } ?: AdSource.BIDDING
    }

    fun setCurrentSource(source: AdSource) {
        currentSource = source.name
        RemaxAds.changeFixedPlatform(source.platform)
    }

    fun getAllSources(): List<AdSource> = AdSource.entries
}
