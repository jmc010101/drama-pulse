package com.kineticafeel.push

import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class PushPeriodicSchedulerAndroidTest {
    @Test fun restoresThirtyMinuteWorkAndIgnoresServiceTimerSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = WorkManager.getInstance(context)
        val name = PushPeriodicScheduler.UNIQUE_WORK_NAME
        val global = PushConfigParser.parseGlobal(context.assets.open("push/push_global.json").bufferedReader().use { it.readText() })
        manager.cancelUniqueWork(name).result.get(10, TimeUnit.SECONDS)
        fun pending() = manager.getWorkInfosForUniqueWork(name).get(10, TimeUnit.SECONDS).filter { !it.state.isFinished }
        try {
            val old = PeriodicWorkRequestBuilder<PushPeriodicWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES).build()
            manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, old).result.get(10, TimeUnit.SECONDS)
            PushPeriodicScheduler.schedule(context, global).result.get(10, TimeUnit.SECONDS)
            val updated = pending().single()
            assertEquals(old.id, updated.id)
            assertEquals(WorkInfo.State.ENQUEUED, updated.state)
            assertEquals(TimeUnit.MINUTES.toMillis(30), updated.periodicityInfo?.repeatIntervalMillis)
            assertEquals(TimeUnit.MINUTES.toMillis(30), updated.initialDelayMillis)
            PushPeriodicScheduler.schedule(context, global).result.get(10, TimeUnit.SECONDS)
            val unchanged = pending().single()
            assertEquals(updated.id, unchanged.id)
            assertEquals(updated.nextScheduleTimeMillis, unchanged.nextScheduleTimeMillis)

            PushPeriodicScheduler.schedule(context, global.copy(timer = global.timer.copy(serviceTimerIntervalMinutes = 45)))
                .result.get(10, TimeUnit.SECONDS)
            val changed = pending().single()
            assertEquals(updated.id, changed.id)
            assertEquals(TimeUnit.MINUTES.toMillis(30), changed.periodicityInfo?.repeatIntervalMillis)
            PushPeriodicScheduler.schedule(context, global.copy(timer = global.timer.copy(enabled = false)))
                .result.get(10, TimeUnit.SECONDS)
            assertEquals(updated.id, pending().single().id)
            assertEquals(TimeUnit.MINUTES.toMillis(30), pending().single().periodicityInfo?.repeatIntervalMillis)
            PushPeriodicScheduler.schedule(context, global).result.get(10, TimeUnit.SECONDS)
            assertEquals(1, pending().size)
            PushPeriodicScheduler.schedule(context, global.copy(enabled = false)).result.get(10, TimeUnit.SECONDS)
            assertTrue(pending().isEmpty())
        } finally { manager.cancelUniqueWork(name).result.get(10, TimeUnit.SECONDS) }
    }
}
