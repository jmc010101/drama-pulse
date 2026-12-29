package com.kineticafeel.shortdrama.pushintegration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

internal inline fun <T> residentUpdateAttempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}

/** Keep listening after a failed update; the next lifecycle/config refresh can recover. */
internal suspend fun <T> Flow<T>.collectResidentUpdates(
    onFailure: (Throwable) -> Unit,
    update: suspend (T) -> Unit,
) {
    collectLatest { value ->
        residentUpdateAttempt { update(value) }.onFailure(onFailure)
    }
}
