package com.kineticafeel.shortdrama.data.economy

internal enum class OkSpinOutcome(val analyticsValue: String?) {
    QUALIFIED("qualified"),
    INSUFFICIENT_PLAY_TIME("insufficient_play_time"),
    INSUFFICIENT_PLAY_TIME_NO_QUOTA("insufficient_play_time"),
    DAILY_LIMIT("daily_limit"),
    LAUNCH_FAIL("launch_fail"),
    UNAVAILABLE(null),
    DUPLICATE(null),
}

internal fun okSpinOutcome(loaded: Boolean, elapsedMillis: Long, minimumPlayMillis: Long,
                           dayGrants: Int, dailyLimit: Int): OkSpinOutcome {
    val quotaExhausted = dayGrants >= dailyLimit
    return when {
        !loaded -> OkSpinOutcome.LAUNCH_FAIL
        elapsedMillis < minimumPlayMillis -> if (quotaExhausted) {
            OkSpinOutcome.INSUFFICIENT_PLAY_TIME_NO_QUOTA
        } else {
            OkSpinOutcome.INSUFFICIENT_PLAY_TIME
        }
        quotaExhausted -> OkSpinOutcome.DAILY_LIMIT
        else -> OkSpinOutcome.QUALIFIED
    }
}

/** 列表首次显示后，只累计本次会话的前台可见时间。 */
internal class OkSpinTimer(private val now: () -> Long) {
    private var visible = false
    private var closed = false
    private var startedAt: Long? = null
    private var accumulated = 0L

    var everLoaded: Boolean = false
        private set

    fun setVisible(visible: Boolean) {
        this.visible = visible
        sync()
    }

    fun onListOpened() {
        if (closed || everLoaded) return
        everLoaded = true
        sync()
    }

    fun elapsedMillis(): Long = accumulated + (startedAt?.let { (now() - it).coerceAtLeast(0) } ?: 0)

    fun remainingSeconds(minimumPlayMillis: Long): Long {
        val remainingMillis = minimumPlayMillis - elapsedMillis()
        return if (remainingMillis > 0) (remainingMillis - 1) / 1_000 + 1 else 0
    }

    fun close(): Long {
        closed = true
        sync()
        return accumulated
    }

    private fun sync() {
        if (visible && everLoaded && !closed) {
            if (startedAt == null) startedAt = now()
        } else {
            accumulated = elapsedMillis()
            startedAt = null
        }
    }
}
