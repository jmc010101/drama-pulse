package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.config.RemoteConfigCenter
import net.corekit.core.log.CoreLogger
import net.corekit.core.report.ReportDataManager

/**
 * 上报 Firebase Remote Config 下发的分组参数。
 *
 * 远端 key: Grouping
 * 下发值: xxx
 * 上报事件 / 自定义信号值: Grouping_xxx
 */
object RemoteGroupingReporter {
    private const val LOG = "RemoteGrouping"
    private const val KEY_GROUPING = "Grouping"

    suspend fun report() {
        runCatching {
            RemoteConfigCenter.awaitReady()
            val group = RemoteConfigCenter.getString(KEY_GROUPING).trim()
            if (group.isEmpty()) {
                CoreLogger.d("$LOG: skip, empty $KEY_GROUPING")
                return
            }

            val value = "${KEY_GROUPING}_$group"
            RemoteConfigCenter.setCustomSignal(KEY_GROUPING, value)
            ReportDataManager.reportData(value, emptyMap())
            CoreLogger.d("$LOG: reported $value")
        }.onFailure { e ->
            CoreLogger.e("$LOG: report failed", e)
        }
    }
}
