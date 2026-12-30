package com.kineticafeel.shortdrama.ad

import com.remax.ads.AdEvent
import com.remax.ads.AdFormat
import com.remax.ads.AdSlot
import com.remax.ads.AdUnit
import com.remax.ads.Event
import com.remax.ads.InventoryStatus
import com.remax.ads.ReMax
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** 独立远端键仍只接受正整型毫秒数，非法值回退旧竞价上限。 */
internal fun bidTimeoutMillis(json: String?): Long {
    val value = (json.adConfigJsonValue() as? JSONObject)?.opt("bid_load_timeout_ms")
    return (value as? Number)?.toString()?.toIntOrNull()?.takeIf { it > 0 }?.toLong() ?: 8_000L
}

/**
 * 同一 position 的所有平台和形态共用加载上限。全屏首份库存出现后再给其它平台最多 500ms，
 * 无填充不会启动这个短窗口。仅短窗口提前截断返回 true，达到总加载上限按旧版视为正常截止。
 */
internal suspend fun awaitBidWindow(
    timeoutMillis: Long,
    fullscreen: Boolean,
    hasInventory: () -> Boolean = { true },
    load: suspend CoroutineScope.(onReady: () -> Unit) -> Unit,
): Boolean = withTimeoutOrNull(timeoutMillis) {
    val first = CompletableDeferred<Unit>()
    val loading = async { load { if (fullscreen) first.complete(Unit) } }
    select {
        loading.onAwait { false }
        first.onAwait {
            var pending = withTimeoutOrNull(500L) { loading.await() } == null
            // 已有候选可能刚过期或已被另一展示取走。沿用本轮总超时，只要还有平台在加载，
            // 就等到重新有库存再截止。官方池没有逐条填充事件，和库存等待一样每 50ms 复查。
            while (pending && !hasInventory()) {
                pending = withTimeoutOrNull(50L) { loading.await() } == null
            }
            if (pending) loading.cancel()
            pending
        }
    }
} ?: false

/**
 * awaitReady 只保证首份库存。订阅早于 load，避免快平台同步返回时漏掉其终态。
 * 不同位置可共享同一广告单元，按形态、平台、单元 ID 对齐。只读事件，不再次投递。
 */
internal suspend fun awaitSlotBids(
    pending: MutableSet<AdUnit>,
    events: Flow<AdEvent>,
    inventory: () -> List<InventoryStatus.UnitStatus>,
    onReady: () -> Unit,
    load: suspend () -> Boolean,
) = coroutineScope {
    if (pending.isEmpty()) return@coroutineScope
    val singleUnit = pending.size == 1
    val finished = CompletableDeferred<Boolean>()
    val observer = launch(start = CoroutineStart.UNDISPATCHED) {
        var filled = false
        events.collect { event ->
            if (event.type != Event.LOADED && event.type != Event.LOAD_FAIL) return@collect
            val matched = pending.removeAll { unit ->
                event.format == unit.format && event.attributes["ad_platform"] == unit.platform.wire &&
                    event.attributes["ad_unit_name"] == unit.id
            }
            if (!matched) return@collect
            if (event.type == Event.LOADED) filled = true
            if (pending.isEmpty()) finished.complete(filled)
        }
    }
    try {
        val loading = async(start = CoroutineStart.UNDISPATCHED) { load() }
        // 旧渠道可能没有配置 GAM 等平台的 ID。SDK 会继续等配置补齐，
        // 但已经参竞的单元全都失败时，本轮不必为缺席的平台再等到总超时。
        val ready = select<Boolean> {
            loading.onAwait { it }
            finished.onAwait { filled ->
                if (filled) loading.await() else {
                    loading.cancel()
                    false
                }
            }
        }
        if (!ready || singleUnit) pending.clear()
        if (!ready) return@coroutineScope
        onReady()
        while (pending.isNotEmpty()) {
            for (state in inventory()) {
                if ((state.regularReadyCount ?: 0) > 0 || state.poolAvailability == InventoryStatus.PoolAvailability.READY) {
                    pending.remove(state.unit)
                }
            }
            if (pending.isEmpty()) break
            // 官方池可能只有库存快照变化，没有逐单元的 ad_loaded。仅在等待 Google 时复查。
            if (pending.any { it.platform.google }) withTimeoutOrNull(50L) { finished.await() }
            else finished.await()
        }
    } finally {
        observer.cancel()
    }
}

/** 仅返回在全屏短窗口截止时尚未结束的单元。形态、平台相同的多个 ID 统一由竞价埋点去重。 */
internal suspend fun ReMax.awaitBidInventory(
    position: String,
    format: AdFormat,
    primary: AdSlot,
    competitor: AdSlot? = null,
): Set<AdUnit> {
    fun eligible(type: AdFormat): MutableSet<AdUnit> {
        val platforms = frequencyStatus(type).eligiblePlatforms
        return resolveUnits(position, type).filterTo(mutableSetOf()) { it.platform in platforms }
    }
    val units = eligible(format)
    val others = if (competitor != null) eligible(AdFormat.INTERSTITIAL) else mutableSetOf()
    // 只有一个形态参与且已有缓存时即时使用，其余平台后台补货。热启仅用缓存，不进入此函数。
    if (others.isEmpty() && primary.isReady()) {
        primary.load()
        return emptySet()
    }
    if (units.isEmpty() && competitor?.isReady() == true) {
        competitor.load()
        return emptySet()
    }
    val timeout = withContext(Dispatchers.IO) { bidTimeoutMillis(RemaxAds.readValue("Ad_Load_Config")) }
    suspend fun wait(slot: AdSlot, candidates: MutableSet<AdUnit>, onReady: () -> Unit) {
        awaitSlotBids(candidates, events, { slot.inventoryStatus().units }, onReady) {
            // SDK 在主线程合并 load 和 awaitReady。显式 load 让首份就绪后其余平台继续竞价，
            // 也让冷启动开屏的落选库存可在过期后自动补货。
            slot.load()
            slot.isReady() || slot.awaitReady().isSuccess
        }
    }
    val fullscreen = format != AdFormat.NATIVE && format != AdFormat.BANNER
    val cutShort = awaitBidWindow(timeout, fullscreen, hasInventory = {
        primary.isReady() || competitor?.isReady() == true
    }) { onReady ->
        if (competitor != null) launch { wait(competitor, others, onReady) }
        wait(primary, units, onReady)
    }
    return if (cutShort) units + others else emptySet()
}
