package com.kineticafeel.shortdrama.ui.screens.player

/** Thresholds are in wall-clock playback time, so 2x playback requires twice as much media. */
internal object VideoPreloadPolicy {
    const val INITIAL_BYTES = 512L * 1024
    const val CHUNK_BYTES = 2L * 1024 * 1024
    fun isVisible(enabled: Boolean, screenForeground: Boolean, appForeground: Boolean, inPip: Boolean, adShowing: Boolean): Boolean =
        enabled && (inPip || (appForeground && (screenForeground || adShowing)))

    fun budget(bufferedMs: Long, speed: Float, buffering: Boolean, fullyBuffered: Boolean, maxBytes: Long, previousBudget: Long = 0): Long {
        if (buffering) return 0
        val playableMs = bufferedMs / speed.coerceAtLeast(0.1f)
        return when {
            fullyBuffered || playableMs >= 20_000 || (previousBudget == maxBytes && playableMs >= 12_000) -> maxBytes
            playableMs >= 8_000 || (previousBudget > 0 && playableMs >= 4_000) -> minOf(INITIAL_BYTES, maxBytes)
            else -> 0
        }
    }
}

/** Tracks prefetched ranges until playback actually consumes them; repeated reads count once. */
internal class PreloadRangeLedger(private val maxKeys: Int = 128) {
    private val ranges = linkedMapOf<String, MutableList<LongRange>>()

    @Synchronized fun add(key: String, start: Long, length: Long) {
        if (length <= 0) return
        val merged = mutableListOf<LongRange>()
        (ranges.remove(key).orEmpty() + listOf(start until start + length)).sortedBy { it.first }.forEach { range ->
            val last = merged.lastOrNull()
            if (last != null && range.first <= last.last + 1) {
                merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
            } else merged += range
        }
        ranges[key] = merged
        while (ranges.size > maxKeys) ranges.remove(ranges.keys.first())
    }

    @Synchronized fun consume(key: String, start: Long, length: Long): Long {
        val existing = ranges[key] ?: return 0
        val end = start + length
        var consumed = 0L
        val remaining = mutableListOf<LongRange>()
        existing.forEach { range ->
            val left = maxOf(start, range.first)
            val right = minOf(end, range.last + 1)
            if (left < right) {
                consumed += right - left
                if (range.first < left) remaining += range.first until left
                if (right <= range.last) remaining += right..range.last
            } else remaining += range
        }
        if (remaining.isEmpty()) ranges.remove(key) else ranges[key] = remaining
        return consumed
    }
}
