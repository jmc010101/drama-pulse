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

    internal fun withPositionAction(event: String, data: Map<String, Any>): Map<String, Any> {
        if (event != "ad_position") return data
        val attempt = activeAttempt.get()?.takeIf { it.position == data["position"] } ?: return data
        val session = data["session_id"] as? String ?: return data
        if (session.isBlank()) return data
        synchronized(attemptsBySession) {
            attemptsBySession[session] = attempt
            if (attemptsBySession.size > 512) attemptsBySession.remove(attemptsBySession.keys.first())
        }
        return data + ("action_id" to attempt.actionId)
    }

    private fun findAttempt(sessionId: String): AdDisplayAttempt? =
        synchronized(attemptsBySession) { attemptsBySession[sessionId] }

    internal fun prepareThinkingEvent(event: String, data: Map<String, Any>): Map<String, Any> {
        if (event != "ad_sdk_impression" && event != "ad_impression") return withPositionAction(event, data)
        val session = data["session_id"] as? String ?: return data
        val attempt = findAttempt(session)?.takeIf { it.position == data["position"] } ?: return data

        // 两个回调可能乱序。SDK 曝光只确认展示，收益字段由 Bill 原始 ad_impression 提供。
        if (event == "ad_sdk_impression") {
            attempt.recordImpression(session)
            return data
        }
        return data + ("action_id" to attempt.actionId)
    }
}
