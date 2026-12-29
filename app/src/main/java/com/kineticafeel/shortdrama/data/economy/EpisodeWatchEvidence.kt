package com.kineticafeel.shortdrama.data.economy

import kotlin.math.abs
import kotlin.math.floor

internal const val EFFECTIVE_WATCH_MILLIS = 30_000L

/** 一个连续播放区间。媒体位置与单调时钟累计耗时的单位均为毫秒。 */
internal data class PlaybackSlice(val fromMillis: Long, val toMillis: Long, val elapsedMillis: Long) {
    fun subSlice(fromElapsed: Long, toElapsed: Long): PlaybackSlice {
        fun positionAt(elapsed: Long): Long = when (elapsed) {
            0L -> fromMillis
            elapsedMillis -> toMillis
            else -> fromMillis + floor((toMillis - fromMillis) * (elapsed.toDouble() / elapsedMillis)).toLong()
        }
        return PlaybackSlice(positionAt(fromElapsed), positionAt(toElapsed), toElapsed - fromElapsed)
    }
}

/** 同一集的播放或时长更新。自然结束只由当前片源的连续播放尾段产生。 */
internal data class EpisodePlaybackObservation(
    val slice: PlaybackSlice?,
    val durationMillis: Long,
    val atMillis: Long,
    val naturalEndPositionMillis: Long? = null,
)

internal data class WatchedInterval(val startMillis: Long, val endMillis: Long)

internal data class EpisodeWatchEvidence(
    val elapsedMillis: Long = 0,
    val intervals: List<WatchedInterval> = emptyList(),
    val naturalEndPositionMillis: Long? = null,
) {
    fun record(slice: PlaybackSlice): EpisodeWatchEvidence {
        if (slice.elapsedMillis <= 0 || slice.fromMillis < 0 || slice.toMillis < slice.fromMillis) return this
        val elapsed = elapsedMillis + slice.elapsedMillis.coerceAtMost(Long.MAX_VALUE - elapsedMillis)
        if (slice.toMillis == slice.fromMillis) return copy(elapsedMillis = elapsed)
        val next = mergeWatchedIntervals(intervals + WatchedInterval(slice.fromMillis, slice.toMillis))
        // 补看会更新覆盖证据，旧片尾只保留给尚未确认时长的同一次播放结算。
        return copy(elapsedMillis = elapsed, intervals = next, naturalEndPositionMillis = null)
    }

    fun reachNaturalEnd(positionMillis: Long): EpisodeWatchEvidence = copy(
        naturalEndPositionMillis = maxOf(naturalEndPositionMillis ?: 0L, positionMillis).takeIf { it > 0 },
    )

    private fun matchesDuration(durationMillis: Long): Boolean {
        if (durationMillis <= 0) return false
        val tolerance = minOf(250L, durationMillis / 100)
        return (intervals.lastOrNull()?.endMillis ?: 0L) - durationMillis <= tolerance &&
            (naturalEndPositionMillis == null || abs(naturalEndPositionMillis - durationMillis) <= tolerance)
    }

    fun evaluate(durationMillis: Long): EpisodeWatchResult {
        // 时长可能先返回临时值。与实际进度或自然片尾冲突时保留证据，等时长更新再判定。
        if (!matchesDuration(durationMillis)) return EpisodeWatchResult(elapsedMillis, 0, false, false, false)
        val covered = intervals.sumOf { interval ->
            interval.endMillis.coerceAtMost(durationMillis) - interval.startMillis.coerceAtMost(durationMillis)
        }
        val naturalEnd = naturalEndPositionMillis != null
        // ceil(duration * 0.95)，避免使用浮点数比较阈值或进行可能溢出的乘法。
        val complete = naturalEnd && covered >= durationMillis - durationMillis / 20
        val effective = if (durationMillis >= EFFECTIVE_WATCH_MILLIS) elapsedMillis >= EFFECTIVE_WATCH_MILLIS else complete
        return EpisodeWatchResult(elapsedMillis, covered, naturalEnd, effective, complete)
    }

    /** 时长与重播样本一起到达时，先用上次片尾当时的覆盖率判断，不能借用补看的区间。 */
    fun confirmedEndBeforeReplay(observation: EpisodePlaybackObservation): EpisodeWatchResult? {
        if (observation.slice == null || naturalEndPositionMillis == null) return null
        return evaluate(observation.durationMillis).takeIf { it.contentComplete }
    }

    fun withObservation(observation: EpisodePlaybackObservation): EpisodeWatchEvidence {
        val advanced = observation.slice?.let(::record) ?: this
        observation.naturalEndPositionMillis?.let { return advanced.reachNaturalEnd(it) }
        // 时长未确认时，如果补看增加了覆盖，只保留原先已覆盖至片尾 95% 的证据。
        // 片尾位置仅用于决定是否保留，达标仍须用播放器返回的有效时长判断。
        if (naturalEndPositionMillis != null && !matchesDuration(observation.durationMillis)) {
            if (advanced.intervals == intervals || evaluate(naturalEndPositionMillis).contentComplete) {
                return advanced.copy(naturalEndPositionMillis = naturalEndPositionMillis)
            }
        }
        return advanced
    }

    fun encodeIntervals(): String = intervals.joinToString(",") { "${it.startMillis}:${it.endMillis}" }

    companion object {
        fun restore(elapsedMillis: Long, coverage: String, naturalEndPositionMillis: Long?): EpisodeWatchEvidence {
            val intervals = coverage.split(',').mapNotNull { encoded ->
                val start = encoded.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
                val end = encoded.substringAfter(':', "").toLongOrNull() ?: return@mapNotNull null
                if (start >= 0 && end > start) WatchedInterval(start, end) else null
            }
            return EpisodeWatchEvidence(elapsedMillis, mergeWatchedIntervals(intervals), naturalEndPositionMillis)
        }
    }
}

internal data class EpisodeWatchResult(
    val elapsedMillis: Long,
    val coveredMillis: Long,
    val naturalEnd: Boolean,
    val effectiveWatch: Boolean,
    val contentComplete: Boolean,
)

private fun mergeWatchedIntervals(intervals: List<WatchedInterval>): List<WatchedInterval> {
    val merged = mutableListOf<WatchedInterval>()
    for (interval in intervals.sortedBy { it.startMillis }) {
        val previous = merged.lastOrNull()
        if (previous != null && interval.startMillis <= previous.endMillis) {
            merged[merged.lastIndex] = previous.copy(endMillis = maxOf(previous.endMillis, interval.endMillis))
        } else {
            merged.add(interval)
        }
    }
    return merged
}
