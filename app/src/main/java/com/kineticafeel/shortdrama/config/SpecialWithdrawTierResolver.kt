package com.kineticafeel.shortdrama.config

import kotlin.math.roundToLong

/** 当前没有可用于动态提醒的特殊提现档位时的具体原因。 */
enum class SpecialWithdrawUnavailableReason {
    UNSUPPORTED_MARKET,
    NO_SPECIAL_WATCH_TIER,
    REVEAL_CHECK_IN_NOT_MET,
    LOTTERY_NOT_ACTIVATED,
    ALL_HIDDEN,
    UNLOCK_CHECK_IN_NOT_MET,
    CURRENT_TIERS_WITHDRAWN,
    ALL_TIERS_WITHDRAWN,
}

/**
 * 首页提示、播放器浮窗、退出挽留和提现冲刺推送共用的特殊提现档位进度。
 *
 * [Pending] 表示从左到右找到的第一个未完成观看要求的档位；[Ready] 表示当前可用且未提现的
 * 特殊档观看要求均已完成，此时 UI 可以提示立即提现，推送则无需再发冲刺提醒。
 */
sealed interface SpecialWithdrawTierResolution {
    data class Pending(
        val tier: WithdrawTier,
        val remainingEpisodes: Int,
    ) : SpecialWithdrawTierResolution

    data class Ready(val tier: WithdrawTier) : SpecialWithdrawTierResolution

    data class Unavailable(
        val reason: SpecialWithdrawUnavailableReason,
    ) : SpecialWithdrawTierResolution
}

/**
 * 按提现页的展示口径过滤档位，再按金额从左到右解析当前特殊观看档位。
 *
 * 统一规则：
 * 1. 地区启用特殊档、档位为特殊档且 watch > 0；
 * 2. 应用 reveal、抽奖激活、hidesTiers、unlockCheckIn 和提现记录；
 * 3. 观看要求完成（含抽奖一次性门槛覆盖）后继续检查右侧下一档；
 * 4. 所有当前可用档位均完成时返回最高的 [SpecialWithdrawTierResolution.Ready] 档位。
 */
fun resolveSpecialWithdrawTier(
    tiers: List<WithdrawTier>,
    supportsSpecialWithdraw: Boolean,
    watchedEpisodes: Int,
    maxCheckInStreak: Int,
    lotteryDrawn: Boolean,
    pendingLotteryWatchThreshold: Int?,
    withdrawnCents: Set<Long>,
    realPayoutCountsByTierId: Map<String, Int> = emptyMap(),
): SpecialWithdrawTierResolution {
    if (!supportsSpecialWithdraw) {
        return SpecialWithdrawTierResolution.Unavailable(SpecialWithdrawUnavailableReason.UNSUPPORTED_MARKET)
    }

    // 只生成运行时副本，不修改 Firebase / assets 原配置；旧配置无阶梯时 effectiveWatch 等于基础 watch。
    val effectiveTiers = tiers.map { tier ->
        tier.withRuntimeWatchThreshold(
            realPayoutCount = realPayoutCountsByTierId[tier.id] ?: 0,
            pendingLotteryWatchThreshold = pendingLotteryWatchThreshold,
        )
    }

    // 门槛为 0 的抽奖豁免仍属于“有观看要求的特殊档”，不能因为运行时覆盖为 0 而从提醒链路消失。
    val watchTierIds = tiers
        .filter {
            it.isSpecial &&
                it.threshold.effectiveWatch(realPayoutCountsByTierId[it.id] ?: 0) > 0
        }
        .mapTo(mutableSetOf()) { it.id }
    val configured = effectiveTiers
        .filter { it.id in watchTierIds }
        .sortedBy { it.amount }
    if (configured.isEmpty()) {
        return SpecialWithdrawTierResolution.Unavailable(
            SpecialWithdrawUnavailableReason.NO_SPECIAL_WATCH_TIER,
        )
    }
    fun isConsumed(tier: WithdrawTier): Boolean {
        val lifetimeLimit = tier.payout?.lifetimeApiLimit
        return if (lifetimeLimit != null) {
            (realPayoutCountsByTierId[tier.id] ?: 0) >= lifetimeLimit
        } else {
            tier.amountCents() in withdrawnCents
        }
    }
    if (configured.all(::isConsumed)) {
        return SpecialWithdrawTierResolution.Unavailable(
            SpecialWithdrawUnavailableReason.ALL_TIERS_WITHDRAWN,
        )
    }

    val streak = maxCheckInStreak.coerceAtLeast(0)
    val revealed = configured.filter { streak >= it.threshold.revealCheckIn }
    if (revealed.isEmpty()) {
        return SpecialWithdrawTierResolution.Unavailable(
            SpecialWithdrawUnavailableReason.REVEAL_CHECK_IN_NOT_MET,
        )
    }

    val activated = revealed.filter { !it.lotteryGated || lotteryDrawn }
    if (activated.isEmpty()) {
        return SpecialWithdrawTierResolution.Unavailable(
            SpecialWithdrawUnavailableReason.LOTTERY_NOT_ACTIVATED,
        )
    }

    // hidesTiers 的来源需要按提现页的完整基础可见集计算，普通档也可能参与互斥配置。
    val baseVisible = effectiveTiers.filter {
        streak >= it.threshold.revealCheckIn && (!it.lotteryGated || lotteryDrawn)
    }
    val hiddenIds = baseVisible.flatMapTo(mutableSetOf()) { it.hidesTiers }
    val unhidden = activated.filterNot { it.id in hiddenIds }
    if (unhidden.isEmpty()) {
        return SpecialWithdrawTierResolution.Unavailable(SpecialWithdrawUnavailableReason.ALL_HIDDEN)
    }

    val unlocked = unhidden.filter {
        it.threshold.unlockCheckIn <= 0 || streak >= it.threshold.unlockCheckIn
    }
    if (unlocked.isEmpty()) {
        return SpecialWithdrawTierResolution.Unavailable(
            SpecialWithdrawUnavailableReason.UNLOCK_CHECK_IN_NOT_MET,
        )
    }

    val remainingTiers = unlocked.filterNot(::isConsumed)
    if (remainingTiers.isEmpty()) {
        return SpecialWithdrawTierResolution.Unavailable(
            SpecialWithdrawUnavailableReason.CURRENT_TIERS_WITHDRAWN,
        )
    }

    val progress = watchedEpisodes.coerceAtLeast(0)
    val pending = remainingTiers.firstOrNull { tier ->
        progress < tier.threshold.watch
    }
    if (pending != null) {
        return SpecialWithdrawTierResolution.Pending(
            tier = pending,
            remainingEpisodes = (pending.threshold.watch - progress).coerceAtLeast(0),
        )
    }

    return SpecialWithdrawTierResolution.Ready(remainingTiers.last())
}

private fun WithdrawTier.amountCents(): Long = (amount * 100.0).roundToLong()
