package com.kineticafeel.shortdrama.ui.exit

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.SpecialWithdrawGate
import com.kineticafeel.shortdrama.config.RewardBand
import com.kineticafeel.shortdrama.config.RewardConfigLoader
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.resolveSpecialWithdrawTier
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.data.economy.EconomyDao
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.data.economy.LotteryState
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecordEntity
import com.kineticafeel.shortdrama.data.economy.realPayoutCountsByTierId
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.HomeTreasureChestState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToLong

private const val PREFS_NAME = "exit_retention"
private const val KEY_FIRST_SEEN_EPOCH_DAY = "first_seen_epoch_day"
private const val HUNDRED_WITHDRAW_TARGET = 100.0
private const val MAX_ESTIMATED_EPISODES = 999

sealed interface ExitRetentionMessage {
    data class WatchMoreToAmount(val episodes: Int, val amountText: String) : ExitRetentionMessage
    data class OnlyEpisodesLeftToAmount(val episodes: Int, val amountText: String) : ExitRetentionMessage
    data class OnlyEpisodesLeftToThreshold(val episodes: Int) : ExitRetentionMessage
    data object RequirementMet : ExitRetentionMessage
    data object CheckInMissing : ExitRetentionMessage
    data object TreasureMissing : ExitRetentionMessage
    data object MoreTasks : ExitRetentionMessage
}

enum class ExitRetentionSecondaryButton {
    ConfirmExit,
    Exit,
}

enum class ExitRetentionPrimaryAction {
    WatchDrama,
    GoToTask,
    ClaimTreasure,
    OpenWithdraw,
}

enum class ExitRetentionPrimaryButton {
    WatchDrama,
    GoToTask,
    Claim,
    WithdrawNow,
}

data class ExitRetentionPrompt(
    val message: ExitRetentionMessage,
    val secondaryButton: ExitRetentionSecondaryButton,
    val primaryButton: ExitRetentionPrimaryButton,
    val primaryAction: ExitRetentionPrimaryAction,
    val interceptScene: String,
)

@Stable
class ExitRetentionController internal constructor(
    private val balanceStore: BalanceStore,
    private val economyDao: EconomyDao,
    private val prefs: SharedPreferences,
    private val rewardBands: List<RewardBand>,
    private val lotteryStore: LotteryStore,
    initialWithdrawTiers: List<WithdrawTier>,
    private val specialMarketProvider: (() -> Boolean)? = null,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    var appLanguage by mutableStateOf(AppLanguage.ENGLISH)

    private var withdrawTiers by mutableStateOf(initialWithdrawTiers)
    private var balance by mutableStateOf<Double?>(null)
    private var watchedEpisodes by mutableIntStateOf(0)
    private var maxCheckInStreak by mutableIntStateOf(0)
    private var lastCheckInEpochDay by mutableLongStateOf(-1L)
    private var lotteryState by mutableStateOf(LotteryState())
    private var withdrawnCents by mutableStateOf<Set<Long>>(emptySet())
    private var withdrawalRecords by mutableStateOf<List<WithdrawalRecordEntity>>(emptyList())
    private val firstSeenEpochDay: Long = ensureFirstSeenEpochDay()

    internal suspend fun observe() = coroutineScope {
        launch { balanceStore.balance.collect { balance = it } }
        launch {
            economyDao.observeWithdrawWatchProgress().collect { watchedEpisodes = it.eligibleEpisodes }
        }
        launch {
            economyDao.observeCheckIn().collect { checkIn ->
                lastCheckInEpochDay = checkIn?.lastCheckInEpochDay ?: -1L
                maxCheckInStreak = (checkIn?.maxStreakCount ?: 0).coerceAtLeast(0)
            }
        }
        launch { lotteryStore.state.collect { lotteryState = it } }
        launch {
            economyDao.observeWithdrawals().collect { records ->
                withdrawalRecords = records
                withdrawnCents = records
                    .filter { it.status != WithdrawalStatus.FAILED.wire }
                    .mapTo(mutableSetOf()) { it.amountCents }
            }
        }
    }

    fun updateWithdrawTiers(tiers: List<WithdrawTier>) {
        withdrawTiers = tiers
    }

    fun buildPrompt(
        chestState: HomeTreasureChestState?,
        formatAmount: (Double) -> String,
        formatTierAmount: (WithdrawTier) -> String,
    ): ExitRetentionPrompt {
        return if (specialMarketProvider?.invoke() ?: SpecialWithdrawGate.isEnabled(appLanguage)) {
            buildSpecialWithdrawPrompt(formatAmount, formatTierAmount)
        } else {
            buildStandardPrompt(chestState)
        }
    }

    private fun buildSpecialWithdrawPrompt(
        formatAmount: (Double) -> String,
        formatTierAmount: (WithdrawTier) -> String,
    ): ExitRetentionPrompt {
        val amountText = withdrawTiers.firstOrNull { !it.isSpecial && it.amount == HUNDRED_WITHDRAW_TARGET }
            ?.let(formatTierAmount) ?: formatAmount(HUNDRED_WITHDRAW_TARGET)
        val currentBalance = balance ?: 0.0
        val firstDay = isFirstDay()
        if (firstDay && currentBalance < HUNDRED_WITHDRAW_TARGET) {
            return ExitRetentionPrompt(
                message = ExitRetentionMessage.WatchMoreToAmount(
                    episodes = estimateEpisodesToAmount(currentBalance, HUNDRED_WITHDRAW_TARGET),
                    amountText = amountText,
                ),
                secondaryButton = ExitRetentionSecondaryButton.ConfirmExit,
                primaryButton = ExitRetentionPrimaryButton.WatchDrama,
                primaryAction = ExitRetentionPrimaryAction.WatchDrama,
                interceptScene = ReelPerksAnalytics.ExitInterceptScene.BR_DAY1_100_UNMET,
            )
        }

        if (firstDay) {
            val targetTier = withdrawTiers
                .filter { it.isSpecial && it.amountCents() !in withdrawnCents }
                .minByOrNull { it.amount }
            val episodesLeft = targetTier?.let { remainingWatchEpisodes(it) } ?: 0
            if (episodesLeft > 0) {
                return ExitRetentionPrompt(
                    message = ExitRetentionMessage.OnlyEpisodesLeftToAmount(
                        episodes = episodesLeft,
                        amountText = formatTierAmount(requireNotNull(targetTier)),
                    ),
                    secondaryButton = ExitRetentionSecondaryButton.Exit,
                    primaryButton = ExitRetentionPrimaryButton.WatchDrama,
                    primaryAction = ExitRetentionPrimaryAction.WatchDrama,
                    interceptScene = ReelPerksAnalytics.ExitInterceptScene.BR_DAY1_01_UNMET,
                )
            }
            return ExitRetentionPrompt(
                message = ExitRetentionMessage.RequirementMet,
                secondaryButton = ExitRetentionSecondaryButton.Exit,
                primaryButton = ExitRetentionPrimaryButton.WithdrawNow,
                primaryAction = ExitRetentionPrimaryAction.OpenWithdraw,
                interceptScene = ReelPerksAnalytics.ExitInterceptScene.BR_DAY1_01_MET,
            )
        }

        return when (val resolution = resolveSpecialWithdrawTier(
            tiers = withdrawTiers,
            supportsSpecialWithdraw = true,
            watchedEpisodes = watchedEpisodes,
            maxCheckInStreak = maxCheckInStreak,
            lotteryDrawn = lotteryState.drawn,
            pendingLotteryWatchThreshold = lotteryState.pendingWatchThreshold,
            withdrawnCents = withdrawnCents,
            realPayoutCountsByTierId = realPayoutCountsByTierId(withdrawTiers, withdrawalRecords),
        )) {
            is SpecialWithdrawTierResolution.Pending -> ExitRetentionPrompt(
                message = ExitRetentionMessage.OnlyEpisodesLeftToThreshold(
                    episodes = resolution.remainingEpisodes,
                ),
                secondaryButton = ExitRetentionSecondaryButton.Exit,
                primaryButton = ExitRetentionPrimaryButton.WatchDrama,
                primaryAction = ExitRetentionPrimaryAction.WatchDrama,
                interceptScene = ReelPerksAnalytics.ExitInterceptScene.BR_DAY2PLUS_THRESHOLD_UNMET,
            )

            is SpecialWithdrawTierResolution.Ready,
            is SpecialWithdrawTierResolution.Unavailable,
            -> ExitRetentionPrompt(
                message = ExitRetentionMessage.RequirementMet,
                secondaryButton = ExitRetentionSecondaryButton.Exit,
                primaryButton = ExitRetentionPrimaryButton.WithdrawNow,
                primaryAction = ExitRetentionPrimaryAction.OpenWithdraw,
                interceptScene = ReelPerksAnalytics.ExitInterceptScene.BR_DAY2PLUS_THRESHOLD_MET,
            )
        }
    }

    private fun buildStandardPrompt(chestState: HomeTreasureChestState?): ExitRetentionPrompt {
        val (message, interceptScene) = when {
            !signedToday() -> ExitRetentionMessage.CheckInMissing to
                ReelPerksAnalytics.ExitInterceptScene.NON_BR_CHECKIN_UNCLAIMED
            chestState?.isReady == true -> ExitRetentionMessage.TreasureMissing to
                ReelPerksAnalytics.ExitInterceptScene.NON_BR_CHEST_UNCLAIMED
            else -> ExitRetentionMessage.MoreTasks to
                ReelPerksAnalytics.ExitInterceptScene.NON_BR_TASK_INCOMPLETE
        }
        val isTreasureMissing = message == ExitRetentionMessage.TreasureMissing
        return ExitRetentionPrompt(
            message = message,
            secondaryButton = ExitRetentionSecondaryButton.Exit,
            primaryButton = if (isTreasureMissing) {
                ExitRetentionPrimaryButton.Claim
            } else {
                ExitRetentionPrimaryButton.GoToTask
            },
            primaryAction = if (isTreasureMissing) {
                ExitRetentionPrimaryAction.ClaimTreasure
            } else {
                ExitRetentionPrimaryAction.GoToTask
            },
            interceptScene = interceptScene,
        )
    }

    private fun remainingWatchEpisodes(tier: WithdrawTier): Int {
        val payoutCount = realPayoutCountsByTierId(withdrawTiers, withdrawalRecords)[tier.id] ?: 0
        return (tier.threshold.effectiveWatch(payoutCount) - watchedEpisodes).coerceAtLeast(0)
    }

    private fun WithdrawTier.amountCents(): Long = (amount * 100.0).roundToLong()

    private fun estimateEpisodesToAmount(currentBalance: Double, targetAmount: Double): Int {
        if (currentBalance >= targetAmount) return 0
        var balanceCursor = currentBalance.coerceAtLeast(0.0)
        var episodes = 0
        while (balanceCursor < targetAmount && episodes < MAX_ESTIMATED_EPISODES) {
            balanceCursor += estimatedRewardPerEpisode(balanceCursor)
            episodes++
        }
        return episodes.coerceAtLeast(1)
    }

    private fun estimatedRewardPerEpisode(balanceBeforeEpisode: Double): Double {
        val band = rewardBands.firstOrNull {
            it.maxExclusive == null || balanceBeforeEpisode < it.maxExclusive
        } ?: rewardBands.lastOrNull()
        if (band == null) return 1.0
        return ((band.min + band.max) / 2.0).coerceAtLeast(0.01)
    }

    private fun signedToday(): Boolean = lastCheckInEpochDay == todayEpochDay()

    private fun isFirstDay(): Boolean = firstSeenEpochDay == todayEpochDay()

    private fun todayEpochDay(): Long =
        Instant.ofEpochMilli(nowMillis()).atZone(zoneId).toLocalDate().toEpochDay()

    private fun ensureFirstSeenEpochDay(): Long {
        val stored = prefs.getLong(KEY_FIRST_SEEN_EPOCH_DAY, Long.MIN_VALUE)
        if (stored != Long.MIN_VALUE) return stored
        val today = todayEpochDay()
        prefs.edit().putLong(KEY_FIRST_SEEN_EPOCH_DAY, today).apply()
        return today
    }
}

@Composable
fun rememberExitRetentionController(): ExitRetentionController {
    val context = LocalContext.current.applicationContext
    val appLanguage = LocalAppLanguage.current
    val config by remember(context, appLanguage) {
        WithdrawConfigManager.configFlow(context, appLanguage)
    }.collectAsState(initial = WithdrawConfigManager.load(context, appLanguage))
    val controller = remember(context) {
        ExitRetentionController(
            balanceStore = BalanceStore.get(context),
            economyDao = EconomyDatabase.get(context).economyDao(),
            prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
            rewardBands = RewardConfigLoader.exitRetentionRewardBands(context),
            lotteryStore = LotteryStore.get(context),
            initialWithdrawTiers = config.tiers,
            specialMarketProvider = { com.kineticafeel.shortdrama.config.AppMarket.current().supportsSpecialWithdraw },
        )
    }
    controller.appLanguage = appLanguage
    controller.updateWithdrawTiers(config.tiers)
    LaunchedEffect(controller) { controller.observe() }
    return controller
}
