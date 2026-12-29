package com.kineticafeel.push

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes evaluation, notification delivery and ledger updates for every trigger source. */
internal class PushDispatchCoordinator(private val clockMillis: () -> Long) {
    private val mutex = Mutex()
    private val lastShown = mutableMapOf<String, Long>()

    fun receivedAt(): Long = clockMillis()

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }

    // Call these only inside withLock. Use the arrival time captured BEFORE dispatch is queued:
    // even a slow evaluation must not let a waiting trigger repeat a just-delivered type.
    fun isDuplicate(typeId: String, receivedAt: Long): Boolean =
        lastShown[typeId]?.let { receivedAt - it < DUPLICATE_WINDOW_MILLIS } == true

    fun recordShown(typeId: String) { lastShown[typeId] = clockMillis() }

    fun clear() { lastShown.clear() }

    private companion object { const val DUPLICATE_WINDOW_MILLIS = 5_000L }
}
