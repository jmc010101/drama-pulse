package com.kineticafeel.shortdrama.ui.screens.player

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution

internal sealed interface PlayerWatchProgressNotice {
    data class Progress(val addedEpisodes: Int, val remainingEpisodes: Int) : PlayerWatchProgressNotice
    data object Complete : PlayerWatchProgressNotice
}

/** 仅对累计计数的增长发出提示；首轮读取、重复通知和提现基线变化都不触发。 */
internal class PlayerWatchProgressNoticeTracker {
    private var previousTotal: Int? = null
    private var previousBaseline: Int? = null

    fun onProgress(
        total: Int,
        baseline: Int,
        resolve: (watchedEpisodes: Int) -> SpecialWithdrawTierResolution?,
    ): PlayerWatchProgressNotice? {
        val oldTotal = previousTotal
        val oldBaseline = previousBaseline
        previousTotal = total
        previousBaseline = baseline
        if (oldTotal == null || oldBaseline != baseline || total <= oldTotal) return null

        val oldWatched = (oldTotal - baseline).coerceAtLeast(0)
        val watched = (total - baseline).coerceAtLeast(0)
        if (watched <= oldWatched) return null
        // 必须先解析增长前的目标：增长后 resolver 可能已跳到更高档，不能漏掉本档达标提示。
        val target = resolve(oldWatched) as? SpecialWithdrawTierResolution.Pending ?: return null
        val remaining = (target.tier.threshold.watch - watched).coerceAtLeast(0)
        return if (remaining == 0) {
            PlayerWatchProgressNotice.Complete
        } else {
            PlayerWatchProgressNotice.Progress(total - oldTotal, remaining)
        }
    }
}

/** 消费一次性事件；重组、重新进页或恢复前台不重放历史提示。 */
@Composable
internal fun PlayerWatchProgressToasts(controller: PlayerWithdrawHintController, enabled: Boolean) {
    val context = LocalContext.current
    val currentEnabled by rememberUpdatedState(enabled)
    LaunchedEffect(controller, context) {
        var toast: Toast? = null
        try {
            controller.watchProgressNotices.collect { notice ->
                if (currentEnabled) {
                    val text = when (notice) {
                        is PlayerWatchProgressNotice.Progress -> context.getString(
                            R.string.player_watch_progress_toast,
                            notice.addedEpisodes,
                            notice.remainingEpisodes,
                        )
                        PlayerWatchProgressNotice.Complete -> context.getString(R.string.player_watch_complete_toast)
                    }
                    toast?.cancel()
                    toast = Toast.makeText(context, text, Toast.LENGTH_SHORT).also { it.show() }
                }
            }
        } finally {
            toast?.cancel()
        }
    }
}
