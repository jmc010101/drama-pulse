package com.kineticafeel.shortdrama.floating

import com.kineticafeel.shortdrama.data.db.DramaStateEntity
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface FloatingReminderHistoryResult {
    data class Loaded(val drama: DramaStateEntity?) : FloatingReminderHistoryResult
    data object TimedOut : FloatingReminderHistoryResult
}

/** A successful empty query can cancel a plan; a timed-out query must leave it retryable. */
internal suspend fun loadFloatingReminderHistory(
    timeoutMillis: Long = 5_000L,
    read: suspend () -> DramaStateEntity?,
): FloatingReminderHistoryResult = withTimeoutOrNull(timeoutMillis) {
    FloatingReminderHistoryResult.Loaded(read())
} ?: FloatingReminderHistoryResult.TimedOut
