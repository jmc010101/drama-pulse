package com.kineticafeel.push

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.Operation
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

internal class PushPeriodicWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        PushCenter.triggerAndAwait(PushTrigger(PushTriggerSource.PERIODIC_WORK))
        return Result.success()
    }
}

internal object PushPeriodicScheduler {
    const val UNIQUE_WORK_NAME = "cashdrama_push_periodic_trigger"

    const val INTERVAL_MINUTES = 30L

    fun schedule(context: Context, global: PushGlobalPolicy): Operation {
        val manager = WorkManager.getInstance(context)
        if (!global.enabled) {
            return manager.cancelUniqueWork(UNIQUE_WORK_NAME)
        }
        val intervalMinutes = INTERVAL_MINUTES
        val request = PeriodicWorkRequestBuilder<PushPeriodicWorker>(
            intervalMinutes,
            TimeUnit.MINUTES,
        ).setInitialDelay(intervalMinutes, TimeUnit.MINUTES)
            .build()
        // Keep the existing enqueue time and a single periodic job; config refreshes and
        // process restarts must not restart a fresh countdown or create a second trigger.
        return manager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }
}
