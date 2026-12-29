package com.kineticafeel.shortdrama.floating

internal const val FLOATING_DEFAULT_DELAY_MS = 30 * 60 * 1000L
internal const val FLOATING_DAY_MS = 24 * 60 * 60 * 1000L

/** Only a matching, delivered alarm makes the current background plan ready for screen checks. */
internal data class FloatingReminderTriggerState(
    val dueAt: Long = 0,
    val alarmReceived: Boolean = false,
    val scheduleId: String = "",
    val reminderId: String = "",
    val backgroundAt: Long = 0,
    val eligibleAt: Long = 0,
    val lastReportedStage: String = "",
) {
    val ready: Boolean get() = dueAt > 0 && alarmReceived

    fun onAlarm(alarmDueAt: Long, now: Long): FloatingReminderTriggerState =
        if (dueAt > 0 && alarmDueAt == dueAt && now >= dueAt) copy(alarmReceived = true) else this
}

/** Persisted rejection streak; opening the reminder resets it, ordinary app opens do not. */
internal data class FloatingReminderCooldown(val dismissals: Int = 0, val until: Long = 0) {
    fun dismiss(now: Long): FloatingReminderCooldown {
        val count = dismissals + 1
        return if (count >= 3) FloatingReminderCooldown(0, now + 7 * FLOATING_DAY_MS)
        else FloatingReminderCooldown(count, now + FLOATING_DAY_MS)
    }
}

internal fun floatingReminderEligible(
    enabled: Boolean, permission: Boolean, inPip: Boolean, playbackMode: Boolean,
): Boolean = enabled && permission && !inPip && !playbackMode

internal fun floatingReminderDue(
    dueAt: Long, elapsedNow: Long, foreground: Boolean, interactive: Boolean,
    locked: Boolean, cooldownUntil: Long, wallNow: Long,
): Boolean = dueAt > 0 && elapsedNow >= dueAt && !foreground && interactive && !locked && wallNow >= cooldownUntil

/** PiP exit and process stop can arrive in either order. Consume each background transition once. */
internal class FloatingReminderBackgroundState(var foreground: Boolean) {
    var inPip: Boolean = false
        private set
    private var pending: Start? = null

    data class Start(val wallTime: Long, val elapsedTime: Long)

    fun onStart() {
        foreground = true
        pending = null
    }

    fun onStop(wallTime: Long, elapsedTime: Long) {
        foreground = false
        pending = Start(wallTime, elapsedTime)
    }

    fun updatePip(active: Boolean) { inPip = active }

    fun takeReadyStart(): Start? {
        if (foreground || inPip) return null
        return pending.also { pending = null }
    }
}

internal enum class FloatingReminderAfterRead { OBSOLETE, CANCEL, WAIT_FOR_SCREEN, SHOW }

/** Revalidate a suspended database read without abandoning a delivered, still-current plan. */
internal fun floatingReminderAfterRead(
    requested: FloatingReminderTriggerState,
    current: FloatingReminderTriggerState,
    foreground: Boolean,
    eligible: Boolean,
    interactive: Boolean,
    locked: Boolean,
): FloatingReminderAfterRead = when {
    foreground || !current.ready || requested.dueAt != current.dueAt ||
        requested.scheduleId != current.scheduleId -> FloatingReminderAfterRead.OBSOLETE
    !eligible -> FloatingReminderAfterRead.CANCEL
    !interactive || locked -> FloatingReminderAfterRead.WAIT_FOR_SCREEN
    else -> FloatingReminderAfterRead.SHOW
}
