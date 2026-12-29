package com.kineticafeel.shortdrama.config

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.corekit.core.log.CoreLogger

/** 提现页说明文案的独立在线开关，不参与提现资格或进度计算。 */
object WithdrawNoticeConfig {
    const val REWARD_HINT_ENABLED_KEY = "withdraw_special_notice_reward_hint_enabled"
    const val DEFAULT_REWARD_HINT_ENABLED = true

    private val _rewardHintEnabled = MutableStateFlow(DEFAULT_REWARD_HINT_ENABLED)
    val rewardHintEnabled = _rewardHintEnabled.asStateFlow()

    /** 冷启动时读取并缓存；提现页只观察缓存。 */
    suspend fun refreshFromRemote() {
        RemoteConfigCenter.awaitReady()
        // 不用 getBoolean：其缺省 false 无法区分未配置和主动关闭。
        val raw = RemoteConfigCenter.getString(REWARD_HINT_ENABLED_KEY)
        val resolved = raw.trim().lowercase().toBooleanStrictOrNull()
            ?: DEFAULT_REWARD_HINT_ENABLED
        _rewardHintEnabled.value = resolved
        CoreLogger.d(
            "WithdrawNoticeConfig: config loaded, remoteKey=$REWARD_HINT_ENABLED_KEY, " +
                "rawEnabled=$raw, resolvedEnabled=$resolved"
        )
    }
}
