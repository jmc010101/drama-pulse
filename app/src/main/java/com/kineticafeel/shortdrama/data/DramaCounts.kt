package com.kineticafeel.shortdrama.data

import java.util.Locale

/** Counts use the same compact presentation as the original action rail. */
fun formatDramaCount(count: Long?): String {
    if (count == null) return "—"
    val value = count.coerceAtLeast(0)
    val unit = when {
        value >= 1_000_000_000 -> 1_000_000_000L to "B"
        value >= 1_000_000 -> 1_000_000L to "M"
        value >= 1_000 -> 1_000L to "k"
        else -> return value.toString()
    }
    // Truncate to avoid displaying 1000k just below a million.
    val tenths = value / (unit.first / 10)
    return String.format(Locale.US, "%.1f", tenths / 10.0).removeSuffix(".0") + unit.second
}
