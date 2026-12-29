package com.kineticafeel.push

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One loop per service instance. Call start/stop on the service's main thread. */
internal class ResidentPushTimer(
    private val scope: CoroutineScope,
    private val policies: StateFlow<PushTimerPolicy?>,
    private val onTick: suspend () -> Unit,
    private val log: (String, PushTimerPolicy?, Throwable?) -> Unit = { _, _, _ -> },
) {
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            policies.collectLatest { policy ->
                if (policy == null) return@collectLatest
                log("timer_configured", policy, null)
                if (!policy.enabled) return@collectLatest
                // No immediate push, wake lock or catch-up burst after sleep. A config change
                // cancels the old loop; notification updates do not restart the countdown.
                while (isActive) {
                    delay(policy.serviceTimerIntervalMinutes * 60_000L)
                    try {
                        onTick()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        log("timer_tick_error", policy, error)
                    }
                }
            }
        }
    }

    fun stop() {
        if (job == null) return
        job?.cancel()
        job = null
        log("timer_stopped", null, null)
    }
}
