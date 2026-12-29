package com.kineticafeel.shortdrama.ui.screens.player

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kineticafeel.shortdrama.config.PlayerAutoClaimPopupConfig
import com.kineticafeel.shortdrama.config.PlayerAutoClaimPopupMode

/** 弹框本次的实际触发来源，同时用于埋点区分。 */
enum class PlayerAutoClaimPopupTrigger(val analyticsValue: String) {
    EPISODE_INTERVAL("cycle_n"),
    RING_COMPLETE("every_time"),
}

/**
 * 播放器环形奖励的自动提醒弹框控制器。
 *
 * 控制器只处理“何时展示”和防重，弹框内的提现数值仍由
 * [PlayerWithdrawHintController] 提供，从而与右上角浮窗保持完全同源。
 */
@Stable
class PlayerAutoClaimPopupController(
    initialConfig: PlayerAutoClaimPopupConfig = PlayerAutoClaimPopupConfig.DEFAULT,
) {
    var config by mutableStateOf(initialConfig)
        private set

    private var popupEnabled by mutableStateOf(false)

    /** 是否允许播放器自动拉起奖励弹框；由上层金钱功能开关统一控制，不限制地区。 */
    var enabled: Boolean
        get() = popupEnabled
        set(value) {
            popupEnabled = value
            if (!value) pendingTrigger = null
        }

    var pendingTrigger by mutableStateOf<PlayerAutoClaimPopupTrigger?>(null)
        private set

    private var completedEpisodes by mutableIntStateOf(0)
    private var triggerEpisodeCount by mutableIntStateOf(0)
    private var lastHandledRingRound: Int? = null

    /** 模式 2 弹框触发时的集数快照；非待展示状态下返回尚未消费的间隔计数。 */
    val unclaimedEpisodeCount: Int
        get() = if (pendingTrigger == PlayerAutoClaimPopupTrigger.EPISODE_INTERVAL) {
            triggerEpisodeCount
        } else {
            completedEpisodes
        }

    fun updateConfig(next: PlayerAutoClaimPopupConfig) {
        if (config == next) return
        config = next
        completedEpisodes = 0
        triggerEpisodeCount = 0
        lastHandledRingRound = null
        if (!canTrigger()) pendingTrigger = null
    }

    /** 模式 2：剧集播放完成只做独立的内存计数，不在这里判断环形进度或触发弹框。 */
    fun onEpisodeCompleted() {
        if (!enabled || config.mode != PlayerAutoClaimPopupMode.EPISODE_INTERVAL) return
        completedEpisodes++
    }

    /**
     * 环形进度首次到达 100% 时处理一次：noPopup 通知上层记录关闭组曝光；模式 2 在这个
     * 时点检查未消费集数是否达到 N，满足时弹一次并扣除 N，保留超出的集数；未满足时本轮不补弹。
     */
    fun onRingCompleted(
        roundKey: Int,
        onNoPopup: () -> Unit = {},
    ): Boolean {
        if (!enabled) return false
        if (lastHandledRingRound == roundKey) return false
        lastHandledRingRound = roundKey
        return when (config.mode) {
            PlayerAutoClaimPopupMode.EPISODE_INTERVAL -> requestEpisodeInterval()
            PlayerAutoClaimPopupMode.RING_COMPLETE -> request(
                trigger = PlayerAutoClaimPopupTrigger.RING_COMPLETE,
                allowed = true,
            )
            PlayerAutoClaimPopupMode.DISABLED -> {
                onNoPopup()
                false
            }
        }
    }

    fun dismiss() {
        pendingTrigger = null
    }

    /** 领取成功只结束当前弹框；模式 2 尚未消费的间隔集数继续保留。 */
    fun onClaimCompleted() {
        pendingTrigger = null
    }

    private fun requestEpisodeInterval(): Boolean {
        val interval = config.episodeInterval.coerceAtLeast(1)
        if (completedEpisodes < interval || pendingTrigger != null) return false
        triggerEpisodeCount = completedEpisodes
        completedEpisodes -= interval
        pendingTrigger = PlayerAutoClaimPopupTrigger.EPISODE_INTERVAL
        return true
    }

    private fun request(trigger: PlayerAutoClaimPopupTrigger, allowed: Boolean): Boolean {
        if (!allowed || pendingTrigger != null) return false
        pendingTrigger = trigger
        return true
    }

    private fun canTrigger(): Boolean =
        enabled && config.mode != PlayerAutoClaimPopupMode.DISABLED
}
