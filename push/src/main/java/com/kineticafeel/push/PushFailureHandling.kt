package com.kineticafeel.push

import kotlinx.coroutines.CancellationException

/** Recover from operational failures without turning coroutine cancellation into success. */
internal inline fun <T> pushAttempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}

internal suspend fun dispatchPushSafely(
    onFailure: (Throwable) -> Unit,
    dispatch: suspend () -> PushDispatchResult,
): PushDispatchResult = pushAttempt { dispatch() }.getOrElse {
    onFailure(it)
    // Do not retry a partially completed dispatch: it may already have posted a notification.
    PushDispatchResult(skippedReason = "dispatch_error")
}

internal inline fun <T> residentAttempt(operation: String, block: () -> T): Result<T> =
    pushAttempt(block).onFailure { residentFailure(operation, it) }

internal fun residentFailure(operation: String, error: Throwable) {
    PushDebugLogger("ResidentNotification").d("resident_error",
        "operation" to operation, "error" to "${error.javaClass.simpleName}: ${error.message}")
}

/** A broken callback or system call must not prevent the remaining teardown steps. */
internal fun runResidentCleanup(vararg steps: Pair<String, () -> Unit>) {
    var cancellation: CancellationException? = null
    for ((operation, action) in steps) {
        try {
            residentAttempt(operation, action)
        } catch (error: CancellationException) {
            if (cancellation == null) cancellation = error
        }
    }
    cancellation?.let { throw it }
}
