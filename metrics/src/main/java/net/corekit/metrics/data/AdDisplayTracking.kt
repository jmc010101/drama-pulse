package net.corekit.metrics.data

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext

/** An accepted app operation, associated with the SDK session when it emits ad_position. */
class AdDisplayAttempt(val position: String, val actionId: String) {
    private val impressed = AtomicReference<String?>(null)
    val impressionSessionId: String? get() = impressed.get()

    internal fun recordImpression(sessionId: String) {
        impressed.compareAndSet(null, sessionId)
    }
}

object AdDisplayTracking {
    private val activeAttempt = ThreadLocal<AdDisplayAttempt?>()
    private val attemptsBySession = LinkedHashMap<String, AdDisplayAttempt>()

    suspend fun <T> track(attempt: AdDisplayAttempt, show: suspend () -> T): T =
        withContext(activeAttempt.asContextElement(attempt)) { show() }

    /** 在 show 所在协程捕获操作，ReMax 的后台 EventSink 不继承该协程的线程上下文。 */
    fun capture(position: String): AdDisplayAttempt? = activeAttempt.get()?.takeIf { it.position == position }

    internal fun withPositionAction(event: String, data: Map<String, Any>): Map<String, Any> {
        if (event != "ad_position") return data
        return bindPosition(activeAttempt.get(), data)
    }

    fun bindPosition(attempt: AdDisplayAttempt?, data: Map<String, Any>): Map<String, Any> {
        if (attempt == null || attempt.position != data["position"]) return data
        val session = data["session_id"] as? String ?: return data
        if (session.isBlank()) return data
        bindSession(attempt, session)
        return data + ("action_id" to attempt.actionId)
    }

    fun bindSession(attempt: AdDisplayAttempt, session: String) {
        synchronized(attemptsBySession) {
            attemptsBySession[session] = attempt
            if (attemptsBySession.size > 512) attemptsBySession.remove(attemptsBySession.keys.first())
        }
    }

    /** 真正的平台曝光可能早于 show 返回，或早于后台事件分发。任务关页时已能读取关联的会话。 */
    fun confirmPlatformImpression(session: String, position: String) {
        if (session.isBlank()) return
        val attempt = findAttempt(session) ?: capture(position) ?: return
        if (attempt.position == position) attempt.recordImpression(session)
    }

    private fun findAttempt(sessionId: String): AdDisplayAttempt? =
        synchronized(attemptsBySession) { attemptsBySession[sessionId] }

    internal fun prepareThinkingEvent(event: String, data: Map<String, Any>): Map<String, Any> {
        if (event != "ad_sdk_impression" && event != "ad_impression") return withPositionAction(event, data)
        val session = data["session_id"] as? String ?: return data
        val attempt = findAttempt(session)?.takeIf { it.position == data["position"] } ?: return data

        // 两个回调可能乱序。SDK 曝光只确认展示，收益字段由 ReMax 原始 ad_impression 提供。
        if (event == "ad_sdk_impression") {
            attempt.recordImpression(session)
            return data
        }
        return data + ("action_id" to attempt.actionId)
    }
}
