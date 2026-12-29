package com.kineticafeel.shortdrama.ui.screens.withdraw

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.corekit.core.log.CoreLogger
import kotlin.random.Random

/**
 * 仅负责 report 事件投递：独立队列、持久化恢复及 HTTP 429 退避。
 * 通过 sendEvent 注入单次请求，不持有提现控制器，也不调度其他支付接口。
 */
internal class PayoutReportDelivery(
    private val scope: CoroutineScope,
    private val sendEvent: suspend (PayoutEventType, Double, String?, String?, String?) -> Unit,
    storeProvider: () -> PayoutEventStore = { PayoutEventStore() },
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val retryJitterMillis: (Long) -> Long = { Random.nextLong(it / 5L + 1L) },
    transactionQueueProvider: () -> PayoutReportQueue? = { null },
    playbackQueueProvider: () -> PayoutReportQueue? = { null },
) {
    // 延迟到投递作用域中读取磁盘；存储初始化失败也只影响上报，不抛回业务调用方。
    private val store by lazy(storeProvider)
    private val transactionQueues by lazy { listOfNotNull(transactionQueueProvider(), playbackQueueProvider()) }
    private val sendMutex = Mutex()

    init {
        resumePending()
    }

    fun resumePending() { scope.launch { drainSafely() } }

    fun enqueue(eventType: PayoutEventType, value: Double, adType: String?, languageTag: String? = null, marketKey: String? = null) {
        scope.launch {
            try {
                // 先入持久化队列，不等待正在退避的请求释放发送锁。
                store.add(PendingPayoutEvent(type = eventType, value = value, adType = adType, languageTag = languageTag,
                    marketKey = marketKey))
                drainSafely()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                CoreLogger.w("$LOG: unable to queue event=${eventType.name} error=${error.message}")
            }
        }
    }

    private suspend fun drainSafely() {
        try {
            sendMutex.withLock {
                while (true) {
                    val (event, queue) = store.first()?.let { it to store }
                        ?: transactionQueues.firstNotNullOfOrNull { queue -> queue.first()?.let { it to queue } }
                        ?: break
                    if (event.inFlight) {
                        // 上次发送中进程退出，或发送后落盘失败：无法判断是否入账，不能自动重放。
                        CoreLogger.w("$LOG: skip unconfirmed event id=${event.id} type=${event.type.name}")
                        queue.remove(event.id)
                        continue
                    }
                    delay((event.nextAttemptAtMillis - nowMillis()).coerceAtLeast(0L))
                    queue.update(event.copy(inFlight = true))
                    try {
                        sendEvent(event.type, event.value, event.adType, event.languageTag, event.marketKey)
                    } catch (error: CancellationException) {
                        // 保留 inFlight；下次启动不能把结果未知的请求当作未发送事件。
                        throw error
                    } catch (error: Exception) {
                        if (error is PayoutServiceException && error.httpCode == 429) {
                            val retryDelay = retryDelayMillis(event.retryCount, error.retryAfterMillis)
                            queue.update(event.copy(
                                retryCount = (event.retryCount.toLong() + 1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                                nextAttemptAtMillis = nowMillis() + retryDelay,
                            ))
                            CoreLogger.w("$LOG: rate limited id=${event.id} event=${event.type.name} retry_in_ms=$retryDelay")
                            continue
                        }
                        // 业务错误、网络超时等不重试。下一事件仍可正常处理。
                        CoreLogger.w("$LOG: failed id=${event.id} event=${event.type.name} error=${error.message}")
                    }
                    queue.remove(event.id)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // 持久化失败时保留旧状态；不继续发请求，以免恢复时误判已发送事件。
            CoreLogger.w("$LOG: queue processing stopped error=${error.message}")
        }
    }

    private fun retryDelayMillis(retryCount: Int, retryAfterMillis: Long?): Long {
        // Retry-After 不受默认退避上限限制；至少等待一秒，避免 Retry-After: 0 造成忙循环。
        retryAfterMillis?.takeIf { it >= 0L }?.let {
            return it.coerceIn(1_000L, Long.MAX_VALUE - nowMillis().coerceAtLeast(0L))
        }
        val base = (60_000L shl retryCount.coerceIn(0, 4)).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
        return (base + retryJitterMillis(base).coerceIn(0L, base / 5L))
            .coerceAtMost(MAX_RETRY_DELAY_MILLIS)
    }

    private companion object {
        const val LOG = "PayoutReportDelivery"
        const val MAX_RETRY_DELAY_MILLIS = 15 * 60_000L
    }
}
