package com.kineticafeel.shortdrama.floating

import kotlin.math.PI
import kotlin.math.sin

/** Milliseconds within one shared animation clock; long translations retain a quiet tail. */
internal object FloatingReminderButtonTiming {
    const val CYCLE_MS = 1_400f
    const val SWEEP_MS = 500f
    private const val ICON_START_MS = 500f
    private const val ICON_DURATION_MS = 260f
    private const val TEXT_START_MS = 640f
    private const val CHARACTER_DURATION_MS = 200f
    private const val MAX_STAGGER_MS = 320f

    fun iconLift(elapsed: Float): Float = hop(elapsed - ICON_START_MS, ICON_DURATION_MS)

    fun characterLift(elapsed: Float, index: Int, count: Int): Float {
        if (count <= 0 || index !in 0 until count) return 0f
        val stagger = minOf(24f, MAX_STAGGER_MS / (count - 1).coerceAtLeast(1))
        return hop(elapsed - TEXT_START_MS - index * stagger, CHARACTER_DURATION_MS)
    }

    private fun hop(elapsed: Float, duration: Float): Float {
        if (elapsed <= 0f || elapsed >= duration) return 0f
        val wave = sin(PI * elapsed / duration).toFloat()
        return wave * wave
    }
}
