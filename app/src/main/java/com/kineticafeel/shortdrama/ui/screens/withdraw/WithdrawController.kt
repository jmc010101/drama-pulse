package com.kineticafeel.shortdrama.ui.screens.withdraw

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.paymentMethodAnalyticsValue
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.WithdrawTierViewEvent
import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.CurrencyFormatter
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.withRuntimeWatchThreshold
import com.kineticafeel.shortdrama.data.economy.AdRevenueStore
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.data.economy.EconomyDao
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.data.economy.LotteryState
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.data.economy.UserAgeStore
import com.kineticafeel.shortdrama.data.economy.WithdrawWatchActivationStore
import com.kineticafeel.shortdrama.data.economy.WithdrawStateEntity
import com.kineticafeel.shortdrama.data.economy.WithdrawalSettlement
import com.kineticafeel.shortdrama.data.economy.WithdrawWatchCycleEntity
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecordEntity
import com.kineticafeel.shortdrama.data.economy.WithdrawalRepository
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.data.economy.currentCycleStreak
import com.kineticafeel.shortdrama.data.economy.realPayoutCountForTierOnLocalDay
import com.kineticafeel.shortdrama.data.economy.realPayoutCountOnLocalDay
import com.kineticafeel.shortdrama.data.economy.realPayoutCountsByTierId
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.corekit.core.log.CoreLogger

/** 提现阶段：Idle → Confirm → Submitted（本地提交）或 ApiSucceeded（真实 API 成功）。 */
sealed interface WithdrawPhase {
    data object Idle : WithdrawPhase
    data object Confirm : WithdrawPhase
    data object CompleteAccount : WithdrawPhase
    data class PostWatchCheckInRequired(
        val canCheckInToday: Boolean,
    ) : WithdrawPhase

    /**
     * 改道提示（阻塞）：选中的低特殊档（如 0.1）当前可提现，但更高的特殊档（如 0.3）也已满足提现条件，
     * 先弹框提示用户改提更高档；确认即把选中档切到 [higher] 进入既有确认弹框，取消则回 [Idle]。
     * [lower] 为用户原选档，[higher] 为建议改道到的更高档。
     */
    data class SuggestUpgrade(val lower: WithdrawTier, val higher: WithdrawTier) : WithdrawPhase

    /**
     * 提交成功。[amount] 为本次提现的**基准金额**（元，与扣减 / 落记录一致）；[prices] 为该档区域固定
     * 展示价（null 时回退按 [amount] 换算），供成功弹框与档位卡展示一致的金额文案。
     */
    data class Submitted(val amount: Double, val prices: RegionPrices?) : WithdrawPhase

    /** 真实 API 请求成功后的展示快照；不改变记录页的服务端到账状态。 */
    data class ApiSucceeded(
        val originalAmount: Double,
        val market: AppMarket,
        val nextWithdrawal: NextWithdrawal?,
    ) : WithdrawPhase
}

data class NextWithdrawal(val tier: WithdrawTier, val remainingEpisodes: Int)

/** 「立即提现」点击后的校验结果。 */
sealed interface WithdrawGate {
    data object NeedsAccountDetails : WithdrawGate
    /** 通过校验，已进入确认阶段。 */
    data object Allowed : WithdrawGate

    /** 未达门槛（观看集数 / 连续登录天数）：[messageRes] + [arg] 由 UI toast 提示（复用门槛文案）。 */
    data class BlockedThreshold(@StringRes val messageRes: Int, val arg: Int) : WithdrawGate

    /** 余额不足该档金额：[shortfall] 为还差的金额（元），由 UI 格式化后 toast。 */
    data class BlockedBalance(val shortfall: Double) : WithdrawGate

    /** 已激活观看策略达标后，本轮必须等待之后某日签到，由 UI 展示专用失败弹框。 */
    data object BlockedPostWatchCheckIn : WithdrawGate
    data object BlockedLifetimeLimit : WithdrawGate
}

/** 确认提现后的执行结果；普通失败由 UI toast，循环门槛由专用弹框展示。 */
sealed interface WithdrawSubmitResult {
    data object Submitted : WithdrawSubmitResult
    data object BlockedPostWatchCheckIn : WithdrawSubmitResult
    data class Failed(val message: String) : WithdrawSubmitResult
}

/**
 * 「提现」页控制器：持有档位列表 + 当前选中档 + 收款账户 / 广告收益，并驱动整条提现流程。
 *
 * - 初始档位来自 [WithdrawConfigManager]（缓存优先、内置静态配置兜底），保证离线 / 首帧即可渲染。
 * - [observe] 并发收集：收款账户 [PaymentAccountStore] / 广告收益 [AdRevenueStore] / 观看门槛进度 /
 *   连续签到天数 [com.kineticafeel.shortdrama.data.economy.CheckInEntity]，并在启动预拉的在线参数
 *   就绪后应用 Firebase 覆盖（缺失 / 失败静默回退内置）。
 * - 默认不预选任何一档（[selectedIndex] = [NO_SELECTION]），由用户手动点选。
 * - 提现按钮可点条件 [canWithdraw] = 选中档位 + 已绑定收款方式。点击先过门槛校验
 *   [tryStartWithdraw]（观看集数 / 连续签到天数），通过进入确认弹框；[confirm] 执行提现：
 *   已启用地区的特殊档位且广告收益已覆盖该档金额 → 走 [WithdrawPayoutGateway]，否则仅本地记录；两种情况
 *   都落一条本地提现记录作为记录页数据源。美国使用已验证邮箱通过 Tremendous 出款。
 * - 两类「连续签到」门槛（均按历史最高连续签到天数判定、达标即永久生效）：
 *     · [WithdrawThreshold.unlockCheckIn]：未达标时档位仍在 [visibleTiers] 中展示，但 [isTierLocked]
 *       为 true（不可提现）；非巴西地区对特殊档移除此门槛；
 *     · [WithdrawThreshold.revealCheckIn]：未达标时档位被 [visibleTiers] 滤掉、完全不展示，达标后出现。
 */
@Stable
class WithdrawController internal constructor(
    initialTiers: List<WithdrawTier>,
    private val paymentStore: PaymentAccountStore,
    private val adRevenueStore: AdRevenueStore,
    private val withdrawalRepository: WithdrawalRepository,
    private val balanceStore: BalanceStore,
    private val dao: EconomyDao,
    private val payoutController: WithdrawPayoutGateway,
    private val lotteryStore: LotteryStore,
    private val appLanguage: AppLanguage,
    private val payoutErrorCatalog: PayoutErrorCatalog = PayoutErrorCatalog.fallback(),
    private val loadLatestTiers: (suspend () -> List<WithdrawTier>)? = null,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val userAgeDayAt: (Long) -> Int = { 1 },
    private val watchActivationDayAt: (String, Long) -> Int? = { _, _ -> null },
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val market: AppMarket = AppMarket.fromLanguage(appLanguage),
    private val originalCurrencyRate: () -> Double = { market.fallbackUsdRate },
) {
    /** 当前档位全列表（Firebase 覆盖成功时会被替换）。含未达 reveal 门槛 / 未抽奖的待展示档；展示用 [visibleTiers]。 */
    var tiers by mutableStateOf(initialTiers)
        private set

    /**
     * 当前选中档位的金额（元）；null = 尚未选择。以「金额」而非下标记忆选中：reveal 门槛达标后会有新档
     * 插入列表中间，按下标记忆会选错档，按金额则始终指向同一档（各档金额唯一）。
     */
    private var selectedAmount by mutableStateOf<Double?>(null)

    /** 当前已绑定收款账户（null = 未绑定）。由 [observe] 持续同步。 */
    var account by mutableStateOf<PaymentAccount?>(null)
        private set

    private val supportsSpecialWithdraw: Boolean
        get() = market.supportsSpecialWithdraw

    private val paymentMethod: WithdrawPaymentMethod
        get() = market.paymentMethod

    /** 当前地区对应的已绑定收款账户。各地区的收款方式不互相串用。 */
    val currentPaymentAccount: PaymentAccount?
        get() = account?.takeIf { it.matchesMarket(market) }

    /** 当前地区确认弹框 / 提现记录里展示的收款方式名称。 */
    val paymentMethodLabel: String
        get() = if (paymentMethod == WithdrawPaymentMethod.INDONESIA_WALLET) {
            currentPaymentAccount?.targetOrg?.displayName ?: "DANA / OVO / ShopeePay"
        } else paymentMethod.recordLabel()

    /** 当前广告收益（元）。由 [observe] 持续同步。 */
    var adRevenue by mutableStateOf(0.0)
        private set

    /** 当前用户余额（元）。由 [onBalanceChanged] 同步，门槛卡「还差多少金额」与余额校验用。 */
    var balance by mutableStateOf(0.0)
        private set

    private val openedAtMillis = nowMillis()
    private var entryBalance by mutableStateOf<Double?>(null)
    private var entryAdRevenue by mutableStateOf<Double?>(null)
    private var entryTodayUsedCount by mutableStateOf<Int?>(null)
    private var entryCheckInReady by mutableStateOf(false)
    private var entryLotteryReady by mutableStateOf(false)
    private var entryConfigReady by mutableStateOf(loadLatestTiers == null)
    private var tierViewReported = false

    /** 与页面网格共用截断规则，曝光不包含第三行及之后的档位。 */
    val displayedTiers: List<WithdrawTier>
        get() = visibleTiers.take(MAX_DISPLAYED_TIERS)

    /** 每次进入页面仅报一次；余额、签到、抽奖、记录和配置首轮就绪前不报占位数据。 */
    internal suspend fun reportTierViewOnce(
        report: (WithdrawTierViewEvent) -> Unit = ReelPerksAnalytics::withdrawTierView,
    ) {
        if (tierViewReported) return
        val currency = CurrencyFormatter(market)
        val event = snapshotFlow {
            val balanceAtEntry = entryBalance
            val revenueAtEntry = entryAdRevenue
            val countAtEntry = entryTodayUsedCount
            if (!entryCheckInReady || !entryLotteryReady || !entryConfigReady ||
                balanceAtEntry == null || revenueAtEntry == null || countAtEntry == null
            ) null else WithdrawTierViewEvent(
                visibleAmount = displayedTiers.map { tier ->
                    if (tier.isSpecial) currency.formatTierAmount(tier)
                    else currency.formatAbbreviatedTierAmount(tier.prices, tier.amount)
                },
                balance = balanceAtEntry * currency.usdRate,
                adRevenueBalance = revenueAtEntry,
                todayUsedCount = countAtEntry,
            )
        }.filterNotNull().first()
        // 多个等待者同时就绪时也只报一次，不因重组或余额变动重复曝光。
        if (tierViewReported) return
        tierViewReported = true
        report(event)
    }

    /**
     * 特殊档门槛的本轮有效进度，由 [observe] 持续同步。
     * 累计集数包含看剧集数和广告折算集数，扣除上次重置进度时保存的基线。
     */
    var watchedEpisodes by mutableIntStateOf(0)
        private set

    /**
     * 历史最高连续签到天数（check_in.maxStreakCount，单调不减）。带「连续签到门槛」的档位据此判定
     * 是否解锁：一旦历史最高达到门槛即永久解锁，之后断签也不再重新锁定。由 [observe] 持续同步。
     */
    var maxCheckInStreak by mutableIntStateOf(0)
        private set

    /** 当前周期的签到进度；用于和 Tasks 页保持 Live Event 露出条件一致。 */
    var currentCheckInStreak by mutableIntStateOf(0)
        private set

    /**
     * 抽奖运行态（Tasks 页第二天签到抽奖；见 [LotteryStore]）。带 [WithdrawTier.lotteryGated] 的档位据此
     * 控制展示与下一次门槛权益：[LotteryState.drawn] 为 true（抽奖已完成）该档才出现；
     * [LotteryState.pendingWatchThreshold] 非 null 时覆盖下一次本档提现的观看集数。由 [observe] 持续同步。
     */
    var lotteryState by mutableStateOf(LotteryState())
        private set

    /** 提现记录原始快照；真实 API 次数由 recordNo + tierId 推导，旧记录按唯一金额兼容映射。 */
    private var withdrawalRecords by mutableStateOf<List<WithdrawalRecordEntity>>(emptyList())

    private val realPayoutCounts: Map<String, Int>
        get() = realPayoutCountsByTierId(tiers = tiers, records = withdrawalRecords)

    /** 提现流程阶段（驱动确认 / 成功弹框）。 */
    var phase by mutableStateOf<WithdrawPhase>(WithdrawPhase.Idle)
        private set

    /**
     * 是否有一次 [confirm] 正在执行中（提交闸）。点「确认」到结果返回之间为 true：接口慢时窗口可达数秒，
     * 据此 UI 把确认按钮置为 loading 并拦截再次点击，[confirm] 入口也据此早返回，双重防止重复提交
     * （否则连点会并行起多个 confirm，导致重复真实出款 / 多扣余额 / 多落记录）。
     */
    var isSubmitting by mutableStateOf(false)
        private set

    /**
     * 实际展示给用户的档位（网格渲染 + 选中都基于此列表）。两步计算：
     *  1) 基础可见集——滤掉四类不展示的档：
     *     - 未启用特殊档地区的特殊提现档（[WithdrawTier.isSpecial]，如 0.1 / 抽奖 0.3）；
     *     - 未启用特殊档地区的 tier_03（低额引导档仅特殊档地区展示）；
     *     - 未达 reveal 门槛（历史最高连续签到天数 < [WithdrawThreshold.revealCheckIn]）的档（达标后永久出现）；
     *     - [WithdrawTier.lotteryGated] = true 但抽奖尚未完成（[LotteryState.drawn] = false）的档（抽奖结束后永久出现）。
     *  2) 互斥隐藏——基础可见集中任一档的 [WithdrawTier.hidesTiers] 所列 id，再从结果中剔除
     *     （如 tier_02 出现时隐藏 tier_03）。只有「隐藏来源档自身展示」时其隐藏才生效，故其不展示时被隐藏方自动恢复。
     */
    val visibleTiers: List<WithdrawTier>
        get() {
            // 激活龄门槛在读取展示列表（包括用户手动点选 / 提现校验）时按当前时间计算；无需后台定时任务。
            val now = nowMillis()
            val effectiveTiers = tiers.map { tier ->
                val policy = tier.threshold.watchActivationPolicy
                val activationDay = policy.steps
                    .takeIf { it.isNotEmpty() }
                    ?.let { watchActivationDayAt(tier.id, now) }
                withEffectiveWatchThreshold(tier, activationDay)
            }
            val baseVisible = effectiveTiers.filter {
                (supportsSpecialWithdraw || (!it.isSpecial && it.id != HIDE_UNSUPPORTED_MARKET_TIER_ID)) &&
                    maxCheckInStreak >= it.threshold.revealCheckIn &&
                    (!it.lotteryGated || lotteryState.drawn)
            }
            val hiddenIds = baseVisible.flatMapTo(mutableSetOf()) { it.hidesTiers }
            if (hiddenIds.isEmpty()) return baseVisible
            return baseVisible.filterNot { it.id in hiddenIds }
        }

    /** 在不修改原配置的前提下，把本档当前生效的观看门槛投影到运行时副本。 */
    private fun withEffectiveWatchThreshold(tier: WithdrawTier, activationDay: Int?): WithdrawTier {
        return tier.withRuntimeWatchThreshold(
            realPayoutCount = realPayoutCounts[tier.id] ?: 0,
            pendingLotteryWatchThreshold = lotteryState.pendingWatchThreshold,
            activationDay = activationDay,
        )
    }

    /** 当前选中的档位；未选择 / 选中档已不在可见列表中时返回 null。 */
    val selectedTier: WithdrawTier?
        get() = selectedAmount?.let { amount -> visibleTiers.firstOrNull { it.amount == amount } }

    /** 当前选中档在 [visibleTiers] 中的下标（供网格高亮）；未选中返回 [NO_SELECTION]。 */
    val selectedIndex: Int
        get() = selectedAmount?.let { amount -> visibleTiers.indexOfFirst { it.amount == amount } }
            ?: NO_SELECTION

    /** 「立即提现」是否可点：已选档位且已绑定收款方式。 */
    val canWithdraw: Boolean
        get() = selectedTier?.let { !isTierExhausted(it) } == true && currentPaymentAccount != null

    fun isTierExhausted(tier: WithdrawTier): Boolean =
        tier.payout?.lifetimeApiLimit?.let { (realPayoutCounts[tier.id] ?: 0) >= it } == true

    private suspend fun isLifetimeLimitReached(tier: WithdrawTier): Boolean {
        val limit = tier.payout?.lifetimeApiLimit ?: return false
        val counts = realPayoutCountsByTierId(tiers, dao.observeWithdrawals().first())
        return (counts[tier.id] ?: 0) >= limit
    }

    /** 与 Tasks 页同条件：抽奖已完成且仍未到 Day 7 时展示 Live Event 活动提示。 */
    val showLiveEventBanner: Boolean
        get() = lotteryState.drawn && currentCheckInStreak < LIVE_EVENT_TARGET_STREAK

    /**
     * 该档是否仍被「连续签到天数」门槛锁定：
     * 配了有效 [WithdrawThreshold.unlockCheckIn] > 0 且历史最高连续签到天数未达到该值时为 true。
     * 用户次日在 Tasks 自动签到、累计达标后转为 false，且因 maxStreakCount 单调不减而永久解锁。
     */
    fun isTierLocked(tier: WithdrawTier): Boolean {
        val unlockCheckIn = effectiveUnlockCheckIn(tier)
        return unlockCheckIn > 0 && maxCheckInStreak < unlockCheckIn
    }

    /**
     * 是否展示「Day N Unlock」签到角标。角标跟随有效签到门槛：门槛被地区规则移除时角标也不展示。
     */
    fun shouldShowCheckInUnlockBadge(tier: WithdrawTier): Boolean = isTierLocked(tier)

    private fun effectiveUnlockCheckIn(tier: WithdrawTier): Int {
        val unlockCheckIn = tier.threshold.unlockCheckIn
        if (unlockCheckIn <= 0) return 0
        if (!supportsSpecialWithdraw && shouldRemoveCheckInGateForDefaultMarket(tier)) return 0
        return unlockCheckIn
    }

    private fun shouldRemoveCheckInGateForDefaultMarket(tier: WithdrawTier): Boolean =
        tier.isSpecial

    /**
     * 该档观看门槛是否被「抽奖中奖」临时豁免：[WithdrawTier.lotteryGated] 档 + 下一次门槛为 0。
     * 为 true 时本档提现跳过观看门槛，且门槛卡展示满进度。
     * 豁免在本档一次提现成功后消费（见 [confirm]）。
     */
    fun isWatchWaived(tier: WithdrawTier): Boolean =
        tier.lotteryGated && lotteryState.pendingWatchThreshold == 0

    /** 用户点选可见列表中第 [index] 档；再次点击当前档则反选清空。选中态按金额记忆，见 [selectedAmount]。 */
    fun select(index: Int) {
        visibleTiers.getOrNull(index)?.let { tier ->
            if (isTierExhausted(tier)) return
            if (selectedAmount == tier.amount) {
                selectedAmount = null
                return
            }
            selectedAmount = tier.amount
            ReelPerksAnalytics.withdrawTierSelect(
                tierId = tier.id,
                tierAmount = tier.amount,
                isSpecial = tier.isSpecial,
            )
        }
    }

    /**
     * 余额就绪 / 变化时调用：仅记录当前余额（门槛卡「还差多少金额」与余额校验用）。
     * 不再据余额自动预选档位——默认不选，由用户手动点选。balance 为 null（尚未读出）时不处理。
     */
    fun onBalanceChanged(balance: Double?) {
        if (balance == null) return
        this.balance = balance
        if (entryBalance == null) entryBalance = balance
    }

    /**
     * 点击「立即提现」：先校验当前档位门槛（观看集数 / 连续签到天数）与余额。已激活
     * post-watch 循环的档位在观看达标后落 pending 并进失败弹框，不会进入提现确认。其余档位通过后，
     * 若存在「更高的、当前也满足提现条件的特殊档」则进 [WithdrawPhase.SuggestUpgrade]，否则进确认阶段。
     */
    suspend fun tryStartWithdraw(): WithdrawGate {
        val tier = selectedTier ?: return WithdrawGate.BlockedThreshold(R.string.withdraw_threshold_none, 0)
        val savedAccount = paymentStore.account.value?.takeIf { it.matchesMarket(market) }
        if (savedAccount != null && !savedAccount.hasRequiredPayoutDetails) {
            phase = WithdrawPhase.CompleteAccount
            return WithdrawGate.NeedsAccountDetails
        }
        val attemptNow = nowMillis()
        val attemptEpochDay = attemptNow.localEpochDay()
        val loopActive = isPostWatchCheckInLoopActive(tier, attemptNow)
        val existingCycle = if (loopActive) dao.getWithdrawWatchCycle(tier.id) else null
        var canCheckInToday = existingCycle?.let { attemptEpochDay > it.waitingSinceEpochDay } == true
        var gate: WithdrawGate = if (existingCycle != null) {
            WithdrawGate.BlockedPostWatchCheckIn
        } else {
            gateFor(tier)
        }
        if (gate is WithdrawGate.Allowed && loopActive) {
            dao.upsertWithdrawWatchCycle(
                WithdrawWatchCycleEntity(
                    tierId = tier.id,
                    waitingSinceEpochDay = attemptEpochDay,
                    resetWatchProgressOnCheckIn =
                        tier.threshold.watchActivationPolicy.postWatchGate.resetWatchProgressOnCheckIn,
                )
            )
            canCheckInToday = false
            gate = WithdrawGate.BlockedPostWatchCheckIn
        }
        ReelPerksAnalytics.withdrawSubmit(
            tierId = tier.id,
            amount = tier.amount,
            balance = balance,
            gateResult = gate.analyticsGateResult(),
            paymentMethod = analyticsPaymentMethod(),
        )
        if (gate is WithdrawGate.BlockedPostWatchCheckIn) {
            phase = WithdrawPhase.PostWatchCheckInRequired(canCheckInToday = canCheckInToday)
            return gate
        }
        if (gate !is WithdrawGate.Allowed) return gate
        // 选中档已满足：若有更高且当前也满足的特殊档，先提示改道；否则直接进确认。
        val higher = higherEligibleSpecialTier(tier)
        phase = if (higher != null) WithdrawPhase.SuggestUpgrade(lower = tier, higher = higher)
        else WithdrawPhase.Confirm
        return WithdrawGate.Allowed
    }

    private fun isPostWatchCheckInLoopActive(tier: WithdrawTier, timestamp: Long): Boolean {
        val policy = tier.threshold.watchActivationPolicy
        if (policy.steps.isEmpty() || !policy.postWatchGate.isNextDayCheckInLoop) return false
        return watchActivationDayAt(tier.id, timestamp) != null
    }

    private fun Long.localEpochDay(): Long =
        Instant.ofEpochMilli(this).atZone(zoneId).toLocalDate().toEpochDay()

    /**
     * 单档提现门槛闸：仅做「观看集数门槛（含抽奖豁免）/ 连续签到锁 / 余额」校验，不改 [phase]。
     * 供 [tryStartWithdraw] 与改道候选判断 [higherEligibleSpecialTier] 共用，保证两处口径一致。
     */
    private suspend fun gateFor(tier: WithdrawTier): WithdrawGate {
        if (isLifetimeLimitReached(tier)) return WithdrawGate.BlockedLifetimeLimit
        val threshold = tier.threshold
        if (threshold.watch > 0) {
            // threshold 已包含抽奖一次性覆盖；覆盖为 0 时外层直接跳过，正数时按覆盖后的集数校验。
            if (!isWatchWaived(tier) && effectiveWatchedEpisodes() < threshold.watch) {
                return WithdrawGate.BlockedThreshold(R.string.withdraw_threshold_watch, threshold.watch)
            }
        }
        // 连续签到解锁门槛：按地区化后的有效门槛判定，非巴西 tier_03 等移除后不再拦截。
        val unlockCheckIn = effectiveUnlockCheckIn(tier)
        if (unlockCheckIn > 0 && maxCheckInStreak < unlockCheckIn) {
            return WithdrawGate.BlockedThreshold(R.string.withdraw_threshold_checkin, unlockCheckIn)
        }
        // 门槛通过后，余额还需达到该档金额。
        if (balance < tier.amount) {
            return WithdrawGate.BlockedBalance(shortfall = tier.amount - balance)
        }
        return WithdrawGate.Allowed
    }

    /**
     * 找「比选中档金额更高、且当前自身门槛也已通过」的最高**特殊档**（仅特殊档之间互相改道；目前特殊档
     * 为 0.1 / 0.3）。仅从 [visibleTiers] 中找——天然保证如 0.3（tier_02）须抽奖激活后才纳入候选。
     * 无符合项返回 null（不触发改道，照旧直接确认）。
     */
    private suspend fun higherEligibleSpecialTier(selected: WithdrawTier): WithdrawTier? {
        if (!selected.isSpecial) return null
        return visibleTiers
            .filter { it.isSpecial && it.amount > selected.amount }
            .sortedByDescending { it.amount }
            .firstOrNull { gateFor(it) is WithdrawGate.Allowed }
    }

    /** 改道提示框「确认」：把选中档切到更高档（[selectedAmount] 按金额记忆），进入既有确认弹框。 */
    fun acceptSuggestedUpgrade() {
        val suggest = phase as? WithdrawPhase.SuggestUpgrade ?: return
        selectedAmount = suggest.higher.amount
        phase = WithdrawPhase.Confirm
    }

    /** 改道提示框「取消」：关闭并回 Idle，不提现（不改选中档）。 */
    fun dismissSuggestUpgrade() {
        if (phase is WithdrawPhase.SuggestUpgrade) phase = WithdrawPhase.Idle
    }

    /** 关闭确认弹框（取消 / 点外部）。提交进行中忽略，避免中途把 phase 切走与执行中的 confirm 冲突。 */
    fun cancelConfirm() {
        if (isSubmitting) return
        phase = WithdrawPhase.Idle
    }

    fun dismissPostWatchCheckInRequired() {
        if (phase is WithdrawPhase.PostWatchCheckInRequired) phase = WithdrawPhase.Idle
    }

    /**
     * 确认提现并执行：
     *  - 地区特殊档位、广告收益 ≥ 档位金额，且本档当日日龄 API 配额未用完
     *    → 走 [WithdrawPayoutController]，并从广告收益扣减该档金额；
     *  - 其余（特殊档未覆盖 / 普通档）→ 仅本地记录。
     * 两种情况都落一条本地提现记录（待审核）作为记录页数据源，并从本地余额扣减该档金额；若该档有观看
     * 门槛，则同时把基线推进到当前累计观看集数（门槛进度按档清零，下一轮从 0 重新计），随后进入成功阶段。
     *
     * 两个**独立账本**的扣减语义（特殊档被覆盖时同时扣，普通档只扣余额）：
     *  - 余额 [balanceStore]：用户**面板看到的钱**（看剧 / 奖励累积），无论走哪条分支都按档位金额扣；
     *  - 广告收益 [adRevenueStore]：真实广告进账池，是**真出款的资金来源**，仅走真正出款接口时才扣。
     *    二者记的是不同的钱，不是对同一笔重复扣减。
     *
     * 资金一致性：[WithdrawPayoutGateway.submit] 一旦成功即真实出款、不可逆，故其后的「扣广告收益 +
     * 落记录 + 扣余额」收尾用 [NonCancellable] 包裹，避免打款成功后页面被销毁（scope 取消）导致本地
     * 账本没写完、出现「钱已打出但本地无记录 / 未扣余额」的对账缺口。
     */
    suspend fun confirm(): WithdrawSubmitResult {
        // 提交闸：已有一次 confirm 在执行中则直接拒绝。confirm 在第一个 suspend 点（submit 的 IO）之前
        // 同步置位 isSubmitting，故并发的第二次 confirm 必能看到闸已置位而早返回——可靠串行化，杜绝接口
        // 慢时连点并行起多个 confirm 导致的重复真实出款 / 多扣余额 / 多落记录。UI 也据此置 loading 拦点。
        if (isSubmitting) return WithdrawSubmitResult.Failed(payoutErrorMessage())
        isSubmitting = true
        try {
            val tier = selectedTier ?: return WithdrawSubmitResult.Failed(payoutErrorMessage())
            // 确认时重新读数据库，防止旧弹框或未同步的 UI 重复受理一次性档位。
            if (isLifetimeLimitReached(tier)) {
                phase = WithdrawPhase.Idle
                return WithdrawSubmitResult.Failed(payoutErrorMessage())
            }
            val amount = tier.amount
            val originalMarket = market
            val originalAmount = if (originalMarket.supportsSpecialWithdraw) tier.prices?.forMarket(originalMarket) ?: (amount * originalCurrencyRate())
                else amount * originalCurrencyRate()
            val withdrawNowMillis = nowMillis()
            // 防御性复校：即使旧确认框在在线配置刷新后仍存在，已激活循环档也绝不扣款/落记录。
            if (isPostWatchCheckInLoopActive(tier, withdrawNowMillis)) {
                val todayEpochDay = withdrawNowMillis.localEpochDay()
                val existingCycle = dao.getWithdrawWatchCycle(tier.id)
                if (existingCycle == null) {
                    dao.upsertWithdrawWatchCycle(
                        WithdrawWatchCycleEntity(
                            tierId = tier.id,
                            waitingSinceEpochDay = todayEpochDay,
                            resetWatchProgressOnCheckIn =
                                tier.threshold.watchActivationPolicy.postWatchGate.resetWatchProgressOnCheckIn,
                        )
                    )
                }
                phase = WithdrawPhase.PostWatchCheckInRequired(
                    canCheckInToday = existingCycle?.let { todayEpochDay > it.waitingSinceEpochDay } == true,
                )
                return WithdrawSubmitResult.BlockedPostWatchCheckIn
            }
            val adRevenueBefore = adRevenueStore.currentAmount()
            val payoutTier = tier.payout
            val isPayoutFunded = supportsSpecialWithdraw && payoutTier != null && adRevenueBefore >= amount
            val userAgeDay = userAgeDayAt(withdrawNowMillis).coerceAtLeast(1)
            val dailyApiLimit = payoutTier?.effectiveDailyApiLimit(userAgeDay)
            val realPayoutCountToday = if (isPayoutFunded && dailyApiLimit != null) {
                realPayoutCountForTierOnLocalDay(
                    tiers = tiers,
                    records = dao.observeWithdrawals().first(),
                    tierId = tier.id,
                    nowMillis = withdrawNowMillis,
                    zoneId = zoneId,
                )
            } else {
                0
            }
            // maxCount=N 包含第 N 次：已有次数 < N 才能继续走 API；达到 N 后自动走既有本地流程。
            val hasDailyApiQuota = dailyApiLimit == null || realPayoutCountToday < dailyApiLimit
            val capHit = isPayoutFunded && !hasDailyApiQuota
            val isRealPayout = isPayoutFunded && hasDailyApiQuota
            ReelPerksAnalytics.withdrawConfirm(
                tierId = tier.id,
                amount = amount,
                isRealPayout = isRealPayout,
                paymentMethod = analyticsPaymentMethod(),
            )
            // 执行时读权威值（store），而非可能滞后的展示态快照，避免用旧的账户 / 广告收益结算。
            val acc = paymentStore.account.value?.takeIf {
                it.matchesMarket(market) && it.hasRequiredPayoutDetails
            } ?: run {
                reportWithdrawResult(
                    tier = tier,
                    amount = amount,
                    status = ReelPerksAnalytics.WithdrawStatus.FAIL,
                    isRealPayout = isRealPayout,
                    errorCode = "missing_account",
                    capHit = capHit,
                )
                return WithdrawSubmitResult.Failed(payoutErrorMessage())
            }
            val accountText = listOf(acc.keyValue, acc.bankName).filter { it.isNotBlank() }.joinToString(" / ")
            val recordMethod = if (acc.method == WithdrawPaymentMethod.INDONESIA_WALLET) {
                acc.targetOrg.displayName
            } else acc.method.recordLabel()
            var serverRecordNo: String? = null

            // 余额复校：门槛阶段（tryStartWithdraw）查过余额，但确认弹框期间余额可能被并发改动，这里再查
            // 一次，避免按已不足的余额落满额记录（balanceStore.deduct 底层不会扣成负数，但记录金额会失真）。
            if (balanceStore.currentAmount() < amount) {
                reportWithdrawResult(
                    tier = tier,
                    amount = amount,
                    status = ReelPerksAnalytics.WithdrawStatus.FAIL,
                    isRealPayout = isRealPayout,
                    errorCode = "balance_insufficient",
                    capHit = capHit,
                )
                phase = WithdrawPhase.Idle
                return WithdrawSubmitResult.Failed(payoutErrorMessage())
            }

            // 各地区的 payout 档：广告收益覆盖（≥）档位金额时走真正接口、消耗等额广告收益；
            // 否则（普通档无 payout / 特殊档未覆盖）仅本地记录。serverRecordNo 非空即「已真打款」。
            if (payoutTier != null && isRealPayout) {
                var failureMessage = payoutErrorMessage()
                var failureErrorCode = "payout_failed"
                val payoutRecord = runCatching {
                    payoutController.submit(
                        tierIndex = payoutTier.serviceTierIndex,
                        account = acc,
                    )
                }.onFailure {
                    CoreLogger.w("Withdraw: payout request failed tierId=${tier.id}, error=${it.message}")
                    failureMessage = it.toWithdrawErrorMessage()
                    failureErrorCode = it.toWithdrawErrorCode()
                }.getOrNull()
                // 接口失败：直接失败返回，不扣任何账本、不落记录（钱没出，本地保持原样）。
                if (payoutRecord == null) {
                    reportWithdrawResult(
                        tier = tier,
                        amount = amount,
                        status = ReelPerksAnalytics.WithdrawStatus.FAIL,
                        isRealPayout = true,
                        errorCode = failureErrorCode,
                        capHit = capHit,
                    )
                    phase = WithdrawPhase.Idle
                    return WithdrawSubmitResult.Failed(failureMessage)
                }
                CoreLogger.d("Withdraw: payout submitted tierId=${tier.id}, recordNo=${payoutRecord.recordNo}")
                serverRecordNo = payoutRecord.recordNo
            } else {
                if (capHit) {
                    CoreLogger.d(
                        "Withdraw: daily API limit reached tierId=${tier.id} ageDay=$userAgeDay " +
                            "count=$realPayoutCountToday limit=$dailyApiLimit; use local-only"
                    )
                } else {
                    CoreLogger.d("Withdraw: local-only record amount=$amount special=${tier.isSpecial}")
                }
            }

            // 收尾结算：真打款已成功（serverRecordNo != null）时不可逆，整段用 NonCancellable 保护，确保即便
            // 此刻页面被销毁也把本地账本写完，杜绝「已出款但本地无记录」。普通档无真出款，包裹仅为统一、无副作用。
            withContext(NonCancellable) {
                val supportsNameMismatchRefund = originalMarket.supportsPayeeNameCorrection &&
                    serverRecordNo != null && acc.fullName.isNotBlank()
                val consumedLotteryThreshold = if (tier.lotteryGated) lotteryStore.current().pendingWatchThreshold else null
                withdrawalRepository.record(
                    amount = amount,
                    tierId = tier.id,
                    method = recordMethod,
                    originalCurrencyCode = originalMarket.currencyCode,
                    originalAmount = originalAmount,
                    account = accountText,
                    serverRecordNo = serverRecordNo,
                    status = WithdrawalStatus.PENDING,
                    nowMillis = withdrawNowMillis,
                    settlement = WithdrawalSettlement(
                        deductAdRevenue = serverRecordNo != null,
                        resetWatchProgress = tier.threshold.watch > 0 || consumedLotteryThreshold != null,
                        namedApiPayout = supportsNameMismatchRefund,
                        consumedLotteryWatchThreshold = consumedLotteryThreshold,
                    ),
                    settlementKey = serverRecordNo?.let { "${originalMarket.key}:$it" } ?: java.util.UUID.randomUUID().toString(),
                    marketKey = originalMarket.key,
                )
            }
            reportWithdrawResult(
                tier = tier,
                amount = amount,
                status = ReelPerksAnalytics.WithdrawStatus.SUCCESS,
                isRealPayout = isRealPayout,
                errorCode = null,
                capHit = capHit,
            )
            phase = if (serverRecordNo != null) {
                // 读取结算后的权威快照，避免 Flow 尚未派发时仍使用上次门槛或抽奖权益。
                withdrawalRecords = dao.observeWithdrawals().first()
                lotteryState = lotteryStore.current()
                watchedEpisodes = effectiveWatchedEpisodes()
                val nextTier = visibleTiers
                    .filter { it.isSpecial && it.amount > tier.amount }
                    .minByOrNull { it.amount }
                    ?.takeUnless {
                        isTierLocked(it) || isTierExhausted(it) || isPostWatchCheckInLoopActive(it, nowMillis())
                    }
                WithdrawPhase.ApiSucceeded(
                    originalAmount = originalAmount,
                    market = originalMarket,
                    nextWithdrawal = nextTier?.let {
                        NextWithdrawal(it, (it.threshold.watch - watchedEpisodes).coerceAtLeast(0))
                    },
                )
            } else {
                WithdrawPhase.Submitted(amount = amount, prices = tier.prices)
            }
            return WithdrawSubmitResult.Submitted
        } finally {
            // 无论成功 / 失败 / 早返回都复位提交闸，恢复按钮可点（成功路径下弹框已切成功态、按钮不再显示）。
            isSubmitting = false
        }
    }

    private fun Throwable.toWithdrawErrorMessage(): String {
        val error = this as? PayoutServiceException ?: return payoutErrorMessage()
        return payoutErrorMessage(resultCode = error.result, httpCode = error.httpCode)
    }

    private fun payoutErrorMessage(
        resultCode: Int? = null,
        httpCode: Int? = null,
    ): String = payoutErrorCatalog.message(
        language = appLanguage,
        resultCode = resultCode,
        httpCode = httpCode,
    )

    private fun Throwable.toWithdrawErrorCode(): String {
        val error = this as? PayoutServiceException
        error?.httpCode?.takeIf { it !in 200..299 }?.let { return "payout_http_$it" }
        error?.result?.let { return "payout_result_$it" }
        return this::class.simpleName ?: "payout_failed"
    }

    private fun analyticsPaymentMethod(): String = paymentMethodAnalyticsValue(
        paymentMethod, paymentStore.account.value?.takeIf { it.method == paymentMethod },
    )

    private suspend fun reportWithdrawResult(
        tier: WithdrawTier,
        amount: Double,
        status: String,
        isRealPayout: Boolean,
        errorCode: String?,
        capHit: Boolean,
    ) {
        ReelPerksAnalytics.withdrawResult(
            tierId = tier.id,
            amount = amount,
            status = status,
            isRealPayout = isRealPayout,
            adRevenueBalance = adRevenueStore.currentAmount(),
            balanceAfter = balanceStore.currentAmount(),
            paymentMethod = analyticsPaymentMethod(),
            errorCode = errorCode,
            capHit = capHit,
        )
    }

    private fun WithdrawGate.analyticsGateResult(): String =
        when (this) {
            WithdrawGate.NeedsAccountDetails -> "missing_account_details"
            WithdrawGate.Allowed -> ReelPerksAnalytics.WithdrawGateResult.PASS
            WithdrawGate.BlockedLifetimeLimit -> ReelPerksAnalytics.WithdrawGateResult.BLOCKED_LIFETIME_LIMIT
            WithdrawGate.BlockedPostWatchCheckIn ->
                ReelPerksAnalytics.WithdrawGateResult.BLOCKED_POST_WATCH_CHECKIN
            is WithdrawGate.BlockedBalance -> ReelPerksAnalytics.WithdrawGateResult.BLOCKED_BALANCE
            is WithdrawGate.BlockedThreshold -> when (messageRes) {
                R.string.withdraw_threshold_checkin -> ReelPerksAnalytics.WithdrawGateResult.BLOCKED_CHECKIN
                else -> ReelPerksAnalytics.WithdrawGateResult.BLOCKED_WATCH
            }
        }

    /** 关闭结果弹框；后续导航由 UI 按提交类型处理。 */
    fun dismissSubmitted() {
        phase = WithdrawPhase.Idle
    }

    private suspend fun effectiveWatchedEpisodes(): Int =
        dao.getWithdrawWatchProgress().eligibleEpisodes

    /** 把基线推进到当前累计观看集数，使本轮门槛进度清零、下一轮从 0 重新计。 */
    private suspend fun resetWatchBaseline() {
        dao.upsertWithdrawState(WithdrawStateEntity(watchBaselineCount = dao.getWithdrawWatchProgress().total))
    }

    /** 并发收集收款账户 / 广告收益 / 观看门槛进度 / 历史最高签到天数，并应用一次在线档位覆盖。 */
    internal suspend fun observe() = coroutineScope {
        // 打开提现页即打印当前广告收益与现金余额（权威值），方便测试特殊档位「收益是否覆盖该档金额」。
        launch {
            CoreLogger.d(
                "Withdraw open: adRevenue=%.6f, balance=%.2f".format(
                    adRevenueStore.currentAmount(),
                    balanceStore.currentAmount(),
                )
            )
        }
        launch { paymentStore.account.collect { account = it } }
        launch {
            adRevenueStore.revenue.collect {
                adRevenue = it ?: 0.0
                if (entryAdRevenue == null) entryAdRevenue = adRevenue
            }
        }
        launch {
            dao.observeWithdrawWatchProgress().collect { watchedEpisodes = it.eligibleEpisodes }
        }
        launch {
            // 连续签到门槛：复用 Tasks 页写入的同一张 check_in 单行表，取历史最高连续天数
            // （单调不减）→ 达标即永久解锁，断签不重新锁定。
            dao.observeCheckIn().collect { entity ->
                maxCheckInStreak = (entity?.maxStreakCount ?: 0).coerceAtLeast(0)
                currentCheckInStreak = entity?.currentCycleStreak(nowMillis().localEpochDay(), LIVE_EVENT_TARGET_STREAK) ?: 0
                entryCheckInReady = true
            }
        }
        // 抽奖运行态：驱动 lotteryGated 档（tier_02）的展示激活与观看门槛豁免。
        launch {
            lotteryStore.state.collect {
                lotteryState = it
                entryLotteryReady = true
            }
        }
        launch {
            dao.observeWithdrawals().collect {
                withdrawalRecords = it
                if (entryTodayUsedCount == null) {
                    entryTodayUsedCount = realPayoutCountOnLocalDay(it, openedAtMillis, zoneId)
                }
            }
        }
        // 在线档位覆盖与上面的状态收集相互独立：远端拉取/缓存解析出任何异常都不应连带取消
        // 账户 / 余额等本地状态的收集，故单独包一层兜底。
        launch {
            runCatching { applyLatestConfigOnce() }
            entryConfigReady = true
        }
    }

    /** 在线参数就绪后应用统一配置源的最新档位：缓存优先、assets 兜底。失败静默忽略。 */
    private suspend fun applyLatestConfigOnce() {
        val latest = loadLatestTiers?.invoke() ?: return
        CoreLogger.d("Withdraw: 已应用最终提现配置，共 ${latest.size} 个档位")
        tiers = latest
        // 选中态按金额记忆（[selectedAmount]）：覆盖后若该金额档已不存在，[selectedTier] 自动回 null，
        // 无需在此手动复位。
    }

    companion object {
        /** 巴西 PIX 记录 / 接口统一用此方法标识。 */
        const val PIX_METHOD = "PIX"

        /** 美国邮箱收款记录的方法标识。 */
        const val EMAIL_METHOD = "Tremendous"

        /** [selectedIndex] 的「未选择」哨兵：默认不预选任何档位，由用户手动点选。 */
        const val NO_SELECTION = -1
        const val MAX_DISPLAYED_TIERS = 6
        private const val HIDE_UNSUPPORTED_MARKET_TIER_ID = "tier_03"
        private const val LIVE_EVENT_TARGET_STREAK = 7
    }

    private fun WithdrawPaymentMethod.recordLabel(): String = when (this) {
        WithdrawPaymentMethod.PIX -> PIX_METHOD
        WithdrawPaymentMethod.LOCAL -> market.localWithdrawalProfile().channel
        WithdrawPaymentMethod.PAYPAL -> "PayPal"
        WithdrawPaymentMethod.TREMENDOUS -> EMAIL_METHOD
        WithdrawPaymentMethod.INDONESIA_WALLET -> "DANA / OVO / ShopeePay"
    }
}

/** 创建并记住一个 [WithdrawController]，进入页面时并发收集状态 + 应用一次在线配置。 */
@Composable
fun rememberWithdrawController(): WithdrawController {
    val context = LocalContext.current.applicationContext
    val appLanguage = LocalAppLanguage.current
    val currency = LocalCurrencyController.current
    val market = AppMarket.current(appLanguage)
    val payoutErrorCatalog = remember(context) { PayoutErrorCatalog.load(context) }
    val controller = remember(context, appLanguage, market, payoutErrorCatalog) {
        val userAgeStore = UserAgeStore(context)
        val watchActivationStore = WithdrawWatchActivationStore(context)
        val zoneId = ZoneId.systemDefault()
        WithdrawController(
            initialTiers = WithdrawConfigManager.load(context, appLanguage).tiers,
            paymentStore = PaymentAccountStore.get(context),
            adRevenueStore = AdRevenueStore.get(context),
            withdrawalRepository = WithdrawalRepository.get(context),
            balanceStore = BalanceStore.get(context),
            dao = EconomyDatabase.get(context).economyDao(),
            payoutController = WithdrawPayoutController.get(context),
            lotteryStore = LotteryStore.get(context),
            appLanguage = appLanguage,
            market = market,
            originalCurrencyRate = { currency.usdRate },
            payoutErrorCatalog = payoutErrorCatalog,
            loadLatestTiers = {
                WithdrawConfigManager.refreshFromRemote(context, appLanguage)
                WithdrawConfigManager.load(context, appLanguage).tiers
            },
            userAgeDayAt = { timestamp -> userAgeStore.ageDay(timestamp, zoneId) },
            watchActivationDayAt = { tierId, timestamp ->
                watchActivationStore.activationDay(tierId, timestamp, zoneId)
            },
            zoneId = zoneId,
        )
    }
    LaunchedEffect(controller) { controller.observe() }
    return controller
}
