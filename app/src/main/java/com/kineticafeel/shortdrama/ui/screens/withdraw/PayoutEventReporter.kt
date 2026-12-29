package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.content.Context
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.i18n.resolveAppLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import net.corekit.core.log.CoreLogger

/** 广告风控上报与待发队列恢复入口。内容完播由播放达标事务写入待发队列。 */
internal class PayoutEventReporter(
    private val enqueueEvent: (PayoutEventType, Double, String?, String?) -> Unit,
    private val resumePendingEvents: () -> Unit,
) {
    constructor(enqueueEvent: (PayoutEventType, Double, String?, String?) -> Unit) : this(enqueueEvent, {})

    fun reportAdComplete(value: Double, adType: String, marketKey: String? = null) {
        if (!value.isFinite() || value < 0.0) {
            CoreLogger.w("PayoutEventReporter: drop invalid ad value=$value ad_type=$adType")
            return
        }
        enqueueEvent(PayoutEventType.AD_COMPLETE, value, adType, marketKey)
    }

    fun resumePending() = resumePendingEvents()

    companion object {
        @Volatile
        private var instance: PayoutEventReporter? = null

        fun get(context: Context): PayoutEventReporter =
            instance ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                instance ?: run {
                    val delivery = PayoutReportDelivery(
                        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                        storeProvider = { PayoutEventStore.create(appContext) },
                        transactionQueueProvider = { OkSpinPayoutQueue(EconomyDatabase.get(appContext).okSpinPayoutDao()) },
                        playbackQueueProvider = { PlaybackPayoutQueue(EconomyDatabase.get(appContext).economyDao()) },
                        // 仅复用单次 report 请求和登录会话，不给提现接口增加重试。
                        sendEvent = { type, value, adType, languageTag, marketKey ->
                            WithdrawPayoutController.get(appContext).reportEvent(type, value, adType, languageTag, marketKey)
                        },
                    )
                    PayoutEventReporter(
                        enqueueEvent = { type, value, adType, marketKey ->
                            // 在业务事件产生时读取语言，不等异步发送或重试时再读取。
                            delivery.enqueue(type, value, adType, appContext.resolveAppLanguage().tag, marketKey)
                        },
                        resumePendingEvents = delivery::resumePending,
                    ).also { instance = it }
                }
            }
    }
}
