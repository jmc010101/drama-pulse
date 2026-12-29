package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.data.economy.PlaybackReportEntity
import java.util.UUID

/**
 * 两类观看达标事件共用的字段。时长均为毫秒，覆盖率为 0 至 1 的小数。
 * watch_duration_ms 是实际耗时，coverage_duration_ms 是去重后的媒体时长。
 * natural_end 表示已有自然播放到尾的证据，rule_version 标识判定规则版本。
 */
internal fun playbackAnalyticsProperties(report: PlaybackReportEntity): Map<String, Any> = mapOf(
    "drama_id" to report.dramaId,
    "episode_index" to report.episodeIndex,
    "episode_duration_ms" to report.episodeDurationMillis,
    "watch_duration_ms" to report.watchDurationMillis,
    "coverage_duration_ms" to report.coverageDurationMillis,
    "coverage_ratio" to report.coverageDurationMillis.toDouble() / report.episodeDurationMillis,
    "natural_end" to report.naturalEnd,
    "rule_version" to report.ruleVersion,
)

/** 安装标识与本地达标事件键共同生成数数首发 ID，SDK 重试时保持不变。 */
internal fun playbackAnalyticsDeduplicationId(installationId: String, reportId: String): String =
    UUID.nameUUIDFromBytes("$installationId:$reportId".toByteArray(Charsets.UTF_8)).toString()
