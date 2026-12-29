package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.content.Context
import com.kineticafeel.shortdrama.data.economy.EconomyDao
import com.kineticafeel.shortdrama.data.economy.OkSpinPayoutDao
import com.kineticafeel.shortdrama.i18n.resolveAppLanguage
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

internal data class PendingPayoutEvent(
    val type: PayoutEventType,
    val value: Double,
    val adType: String?,
    val id: String = UUID.randomUUID().toString(),
    val retryCount: Int = 0,
    val nextAttemptAtMillis: Long = 0L,
    val inFlight: Boolean = false,
    val languageTag: String? = null,
    val marketKey: String? = null,
)

internal interface PayoutReportQueue {
    suspend fun first(): PendingPayoutEvent?
    suspend fun update(event: PendingPayoutEvent)
    suspend fun remove(id: String)
}

/** 仅由统一上报入口消费。发送前持久化 inFlight，避免进程退出后重放结果未知的请求。 */
internal class PayoutEventStore(
    read: () -> String? = { null },
    private val write: (String) -> Unit = {},
    legacyLanguageTag: String? = null,
) : PayoutReportQueue {
    private var events: List<PendingPayoutEvent> = read()?.let { raw ->
        val array = JSONArray(raw)
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            PendingPayoutEvent(
                id = item.getString("id"),
                type = PayoutEventType.entries.first { it.wire == item.getInt("type") },
                value = item.getDouble("value"),
                adType = if (item.isNull("adType")) null else item.getString("adType"),
                retryCount = item.getInt("retryCount"),
                nextAttemptAtMillis = item.getLong("nextAttemptAtMillis"),
                inFlight = item.getBoolean("inFlight"),
                languageTag = item.optString("languageTag").takeIf { !item.isNull("languageTag") && it.isNotBlank() }
                    ?: legacyLanguageTag,
                marketKey = item.optString("marketKey").takeIf { !item.isNull("marketKey") && it.isNotBlank() },
            )
        }
    }.orEmpty()

    override suspend fun first(): PendingPayoutEvent? = synchronized(this) { events.firstOrNull() }

    @Synchronized
    fun add(event: PendingPayoutEvent) = save(events + event)

    override suspend fun update(event: PendingPayoutEvent) = synchronized(this) {
        save(events.map { if (it.id == event.id) event else it })
    }

    override suspend fun remove(id: String) = synchronized(this) { save(events.filterNot { it.id == id }) }

    private fun save(updated: List<PendingPayoutEvent>) {
        val array = JSONArray()
        updated.forEach { event ->
            array.put(JSONObject().apply {
                put("id", event.id)
                put("type", event.type.wire)
                put("value", event.value)
                put("adType", event.adType ?: JSONObject.NULL)
                put("retryCount", event.retryCount)
                put("nextAttemptAtMillis", event.nextAttemptAtMillis)
                put("inFlight", event.inFlight)
                put("languageTag", event.languageTag ?: JSONObject.NULL)
                put("marketKey", event.marketKey ?: JSONObject.NULL)
            })
        }
        // 必须先落盘再更新内存及发请求；写盘失败时不发送。
        write(array.toString())
        events = updated
    }

    companion object {
        fun create(context: Context): PayoutEventStore {
            val prefs = context.applicationContext
                .getSharedPreferences("payout_pending_events", Context.MODE_PRIVATE)
            return PayoutEventStore(
                read = { prefs.getString("events", null) },
                // 旧队列未记录语言，首次读取时按当前 App 语言接续；后续写盘会补齐标签。
                legacyLanguageTag = context.resolveAppLanguage().tag,
                write = { raw ->
                    if (!prefs.edit().putString("events", raw).commit()) {
                        throw IOException("Unable to persist pending payout events")
                    }
                },
            )
        }
    }
}

/** 互动广告与金币在同一个 Room 事务中落盘，由全局上报队列直接读取。 */
internal class OkSpinPayoutQueue(private val dao: OkSpinPayoutDao) : PayoutReportQueue {
    override suspend fun first(): PendingPayoutEvent? = dao.first()?.let { event ->
        PendingPayoutEvent(
            PayoutEventType.AD_COMPLETE, event.value, "interactive_ad", event.id,
            event.retryCount, event.nextAttemptAtMillis, event.inFlight, event.languageTag, event.market,
        )
    }

    override suspend fun update(event: PendingPayoutEvent) =
        dao.updateDelivery(event.id, event.retryCount, event.nextAttemptAtMillis, event.inFlight)

    override suspend fun remove(id: String) = dao.remove(id)
}

/** 已确认的内容完播沿用旧提现风控事件与重试策略。埋点投递状态由另一消费者维护。 */
internal class PlaybackPayoutQueue(private val dao: EconomyDao) : PayoutReportQueue {
    override suspend fun first(): PendingPayoutEvent? = dao.nextPlaybackPayout()?.let { report ->
        PendingPayoutEvent(
            type = PayoutEventType.CONTENT_COMPLETE,
            value = 0.0,
            adType = null,
            id = report.id,
            retryCount = report.payoutRetryCount,
            nextAttemptAtMillis = report.payoutNextAttemptAtMillis,
            inFlight = report.payoutInFlight,
            languageTag = report.languageTag,
            marketKey = report.marketKey,
        )
    }

    override suspend fun update(event: PendingPayoutEvent) = dao.updatePlaybackPayout(
        event.id, event.retryCount, event.nextAttemptAtMillis, event.inFlight,
    )

    override suspend fun remove(id: String) {
        dao.markPlaybackPayoutHandled(id)
        dao.deleteHandledPlaybackReport(id)
    }
}
