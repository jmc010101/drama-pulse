package com.kineticafeel.shortdrama.ui.uninstall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.SpecialWithdrawGate
import com.kineticafeel.shortdrama.config.UninstallOnlineConfig
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.withRuntimeWatchThreshold
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.data.economy.EconomyDao
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.data.economy.LotteryState
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecordEntity
import com.kineticafeel.shortdrama.data.economy.WithdrawWatchActivationStore
import com.kineticafeel.shortdrama.data.economy.realPayoutCountsByTierId
import com.kineticafeel.shortdrama.data.economy.usdAmount
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.util.UUID
import kotlin.math.roundToLong
import kotlin.random.Random
import net.corekit.core.controller.ChannelUserController

private const val PRIVILEGE_WITHDRAW_TARGET = 300.0
private const val PRIVILEGE_WITHDRAW_TARGET_CENTS = 30_000L
private const val HIGH_OFFER_AMOUNT_CENTS = 30L
private const val LOW_OFFER_AMOUNT_CENTS = 10L
private const val HIGH_OFFER_MAX_REMAINING_EPISODES = 5

enum class UninstallBranch(val wire: String) {
    PRIVILEGE("gift_300_usd"),
    EPISODE_GAP("normal_gap"),
}

enum class UninstallPage {
    OFFER,
    REASONS,
}

enum class UninstallReason(val wire: String) {
    WITHDRAWAL_COMPLICATED("withdrawal_complicated"),
    TOO_MANY_ADS("too_many_ads"),
    NOT_INTERESTED("not_interested"),
    PLAYBACK_ISSUES("playback_issues"),
    OTHER("other"),
}

data class UninstallOffer(
    val branch: UninstallBranch,
    val watchedEpisodes: Int,
    val privilegeThreshold: Int,
    val currentBalance: Double,
    val grantedAmount: Int,
    val withdrawalAmount: Double,
    val remainingEpisodes: Int,
)

data class RandomPlaybackTarget(
    val dramaId: String,
    val episode: Int,
)

internal fun resolveUninstallBranch(
    isPaidUser: Boolean,
    supportsSpecialWithdraw: Boolean,
    watchedEpisodes: Int,
    privilegeThreshold: Int,
): UninstallBranch? = when {
    !isPaidUser -> null
    !supportsSpecialWithdraw || watchedEpisodes < privilegeThreshold -> UninstallBranch.PRIVILEGE
    else -> UninstallBranch.EPISODE_GAP
}

/** 找到 $300 普通档且它确实配置了可激活观看策略；旧在线参数缺策略时返回 null。 */
internal fun findPrivilegeWatchActivationTier(tiers: List<WithdrawTier>): WithdrawTier? =
    tiers.firstOrNull { (it.amount * 100.0).roundToLong() == PRIVILEGE_WITHDRAW_TARGET_CENTS }
        ?.takeIf { it.threshold.watchActivationPolicy.steps.isNotEmpty() }

internal fun activatePrivilegeWatchPolicy(
    tiers: List<WithdrawTier>,
    activate: (String) -> Unit,
): Boolean {
    val tier = findPrivilegeWatchActivationTier(tiers) ?: return false
    activate(tier.id)
    return true
}

@Stable
class UninstallController internal constructor(
    private val balanceStore: BalanceStore,
    private val wallet: RewardWallet,
    private val economyDao: EconomyDao,
    private val lotteryStore: LotteryStore,
    private val dramaRepository: DramaRepository,
    initialTiers: List<WithdrawTier>,
    private val supportsSpecialWithdraw: Boolean,
    private val activateWatchPolicy: (String) -> Unit = {},
) {
    var page by mutableStateOf(UninstallPage.OFFER)
        private set
    var selectedReason by mutableStateOf(UninstallReason.WITHDRAWAL_COMPLICATED)
        private set
    var offer by mutableStateOf<UninstallOffer?>(null)
        private set

    private var tiers = initialTiers
    private var balance = 0.0
    private var watchedEpisodes = 0
    private var privilegeThreshold = UninstallOnlineConfig.currentEpisodeThreshold()
    private var lotteryState = LotteryState()
    private var withdrawalRecords: List<WithdrawalRecordEntity> = emptyList()
    private var balanceSynced = false
    private var watchSynced = false
    private var withdrawalsSynced = false
    private var isPaidUser = false
    private var channelSynced = false
    private var privilegeGrantProcessed = false
    private val privilegeGrantId = "uninstall_privilege:${UUID.randomUUID()}"
    private var grantedAmount = 0
    private val stateMutex = Mutex()

    suspend fun updateTiers(value: List<WithdrawTier>) {
        tiers = value
        rebuildOffer()
    }

    fun openReasons() {
        page = UninstallPage.REASONS
    }

    fun showOffer() {
        page = UninstallPage.OFFER
    }

    fun selectReason(reason: UninstallReason) {
        selectedReason = reason
    }

    suspend fun resolveRandomPlayback(locale: String): RandomPlaybackTarget? {
        val candidates = runCatching {
            dramaRepository.homeFeed(limit = 50, locale = locale)
        }.getOrDefault(emptyList())
        val drama = candidates.randomOrNull() ?: return null
        val episode = Random.nextInt(from = 1, until = drama.episodes.coerceAtLeast(1) + 1)
        return RandomPlaybackTarget(drama.id, episode)
    }

    internal suspend fun observe() = coroutineScope {
        balanceStore.ensureSeeded()
        launch {
            balanceStore.balance.collect {
                balance = it ?: 0.0
                balanceSynced = true
                rebuildOffer()
            }
        }
        launch {
            economyDao.observeWithdrawWatchProgress().collect {
                watchedEpisodes = it.eligibleEpisodes
                watchSynced = true
                rebuildOffer()
            }
        }
        launch {
            lotteryStore.state.collect {
                lotteryState = it
                rebuildOffer()
            }
        }
        launch {
            economyDao.observeWithdrawals().collect {
                withdrawalRecords = it
                withdrawalsSynced = true
                rebuildOffer()
            }
        }
        launch {
            UninstallOnlineConfig.episodeThreshold.collect {
                privilegeThreshold = it
                rebuildOffer()
            }
        }
        launch {
            DramaContentChannelController.channel.collect {
                isPaidUser = it == ChannelUserController.UserChannelType.PAID
                channelSynced = true
                rebuildOffer()
            }
        }
    }

    private suspend fun rebuildOffer() = stateMutex.withLock {
        if (!balanceSynced || !watchSynced || !withdrawalsSynced || !channelSynced) return@withLock
        val branch = resolveUninstallBranch(
            isPaidUser = isPaidUser,
            supportsSpecialWithdraw = supportsSpecialWithdraw,
            watchedEpisodes = watchedEpisodes,
            privilegeThreshold = privilegeThreshold,
        )
        if (branch == null) {
            offer = null
            page = UninstallPage.REASONS
            return@withLock
        }

        if (branch == UninstallBranch.PRIVILEGE) {
            activatePrivilegeWatchPolicy(tiers, activateWatchPolicy)
        }

        if (branch == UninstallBranch.PRIVILEGE && isPaidUser && !privilegeGrantProcessed) {
            val market = AppMarket.current()
            wallet.grantPrivilegeShortfall(privilegeGrantId, BigDecimal.valueOf(PRIVILEGE_WITHDRAW_TARGET),
                System.currentTimeMillis(), market)?.let { receipt ->
                grantedAmount = usdAmount(receipt.entry.amount).intValueExact()
                balance = usdAmount(receipt.balanceAfter).toDouble()
                wallet.report(receipt, withAd = false)
            }
            privilegeGrantProcessed = true
        }

        val progressOffer = resolveProgressOffer()
        offer = UninstallOffer(
            branch = branch,
            watchedEpisodes = watchedEpisodes,
            privilegeThreshold = privilegeThreshold,
            currentBalance = balance,
            grantedAmount = if (branch == UninstallBranch.PRIVILEGE) grantedAmount else 0,
            withdrawalAmount = if (branch == UninstallBranch.PRIVILEGE) {
                PRIVILEGE_WITHDRAW_TARGET
            } else {
                progressOffer.first
            },
            remainingEpisodes = if (branch == UninstallBranch.PRIVILEGE) 0 else progressOffer.second,
        )
    }

    /** 与播放器浮窗共用档位的运行时阶梯门槛和真实提现次数口径。 */
    private fun resolveProgressOffer(): Pair<Double, Int> {
        val payoutCounts = realPayoutCountsByTierId(tiers, withdrawalRecords)
        fun tierAt(amountCents: Long): WithdrawTier? = tiers
            .filter { it.isSpecial }
            .minByOrNull { kotlin.math.abs(it.amountCents() - amountCents) }
            ?.takeIf { kotlin.math.abs(it.amountCents() - amountCents) <= 1L }

        fun runtimeTier(tier: WithdrawTier): WithdrawTier = tier.withRuntimeWatchThreshold(
            realPayoutCount = payoutCounts[tier.id] ?: 0,
            pendingLotteryWatchThreshold = lotteryState.pendingWatchThreshold,
        )

        val high = tierAt(HIGH_OFFER_AMOUNT_CENTS)?.let(::runtimeTier)
        val highRemaining = high?.let {
            (it.threshold.watch - watchedEpisodes).coerceAtLeast(0)
        }
        if (high != null && highRemaining != null && highRemaining <= HIGH_OFFER_MAX_REMAINING_EPISODES) {
            return high.amount to highRemaining
        }

        val low = tierAt(LOW_OFFER_AMOUNT_CENTS)?.let(::runtimeTier)
        if (low != null) {
            return low.amount to (low.threshold.watch - watchedEpisodes).coerceAtLeast(0)
        }
        return (high?.amount ?: 0.1) to (highRemaining ?: 0)
    }

    private fun WithdrawTier.amountCents(): Long = (amount * 100.0).roundToLong()
}

@Composable
fun rememberUninstallController(): UninstallController {
    val context = LocalContext.current.applicationContext
    val language = LocalAppLanguage.current
    val supportsSpecialWithdraw = com.kineticafeel.shortdrama.config.AppMarket.current().supportsSpecialWithdraw
    val config by remember(context, language) {
        WithdrawConfigManager.configFlow(context, language)
    }.collectAsState(initial = WithdrawConfigManager.load(context, language))
    val controller = remember(context, supportsSpecialWithdraw) {
        val watchActivationStore = WithdrawWatchActivationStore(context)
        UninstallController(
            balanceStore = BalanceStore.get(context),
            wallet = RewardWallet.get(context),
            economyDao = EconomyDatabase.get(context).economyDao(),
            lotteryStore = LotteryStore.get(context),
            dramaRepository = DramaRepository.get(context),
            initialTiers = config.tiers,
            supportsSpecialWithdraw = supportsSpecialWithdraw,
            activateWatchPolicy = { tierId ->
                watchActivationStore.activate(tierId, System.currentTimeMillis())
            },
        )
    }
    LaunchedEffect(controller) { controller.observe() }
    LaunchedEffect(controller, config.tiers) { controller.updateTiers(config.tiers) }
    return controller
}
