package com.kineticafeel.shortdrama.pushintegration

import android.content.Context
import com.kineticafeel.push.FcmUploadOptions
import com.kineticafeel.push.PushAssetResolver
import com.kineticafeel.push.PushBadgeEligibilityProvider
import com.kineticafeel.push.PushCandidate
import com.kineticafeel.push.PushCandidateProvider
import com.kineticafeel.push.PushCandidateResult
import com.kineticafeel.push.PushCenter
import com.kineticafeel.push.PushEvaluationRequest
import com.kineticafeel.push.PushInstallOptions
import com.kineticafeel.push.PushLifecycleListener
import com.kineticafeel.push.PushRemoteConfigProvider
import com.kineticafeel.push.PushTriggerSource
import com.kineticafeel.push.PushTypeIds
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.MainActivity
import com.kineticafeel.shortdrama.config.MoneyConfigLoader
import com.kineticafeel.shortdrama.config.RemoteConfigCenter
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import com.kineticafeel.shortdrama.config.SpecialWithdrawUnavailableReason
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.resolveSpecialWithdrawTier
import com.kineticafeel.shortdrama.data.CurrencyFormatter
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.MoneyDisplay
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.data.economy.RewardCenter
import com.kineticafeel.shortdrama.data.economy.rewardBusinessDay
import com.kineticafeel.shortdrama.ui.components.toUiState
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.data.economy.realPayoutCountsByTierId
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import net.corekit.core.controller.ChannelUserController
import com.kineticafeel.push.ResidentNotifications
import com.kineticafeel.push.CashOutMarketingConfigKeys

object ReelPerksPushIntegration {
    fun install(context: Context) {
        val appContext = context.applicationContext
        ResidentNotifications.clearStale(appContext)
        val candidateSource = ReelPerksPushCandidateSource(appContext)
        PushCenter.install(
            context = appContext,
            options = PushInstallOptions(
                launchActivityClassName = MainActivity::class.java.name,
                fcmUpload = FcmUploadOptions(
                    baseUrl = BuildConfig.FCM_UPLOAD_BASE_URL,
                    path = BuildConfig.FCM_UPLOAD_PATH,
                    secret = BuildConfig.FCM_UPLOAD_SECRET,
                    packageOverride = BuildConfig.FCM_UPLOAD_PACKAGE,
                    tokenParam = BuildConfig.FCM_UPLOAD_TOKEN_PARAM,
                    userIdParam = BuildConfig.FCM_UPLOAD_USER_ID_PARAM,
                    packageParam = BuildConfig.FCM_UPLOAD_PACKAGE_PARAM,
                    signatureParam = BuildConfig.FCM_UPLOAD_SIGNATURE_PARAM,
                ),
            ),
            candidateProvider = candidateSource,
            lifecycleListener = candidateSource,
            assetResolver = PushAssetResolver { 0 },
            badgeEligibilityProvider = PushBadgeEligibilityProvider {
                DramaContentChannelController.currentChannel() ==
                    ChannelUserController.UserChannelType.PAID
            },
            reporter = PushTrackingController,
            cashOutMarketingDataProvider = CashOutMarketingDataSource(appContext),
            remoteConfigProvider = object : PushRemoteConfigProvider {
                override suspend fun contentJson(): String? {
                    RemoteConfigCenter.awaitReady()
                    return RemoteConfigCenter.getString(PUSH_CONTENT_REMOTE_KEY)
                }

                override suspend fun policyJson(): String? {
                    RemoteConfigCenter.awaitReady()
                    return RemoteConfigCenter.getString(PUSH_POLICY_REMOTE_KEY)
                }

                override suspend fun globalJson(): String? {
                    RemoteConfigCenter.awaitReady()
                    return RemoteConfigCenter.getString(PUSH_GLOBAL_REMOTE_KEY)
                }

                override suspend fun cashOutMarketingContentJson(): String? {
                    RemoteConfigCenter.awaitReady()
                    return RemoteConfigCenter.getString(CashOutMarketingConfigKeys.CONTENT_REMOTE_KEY)
                }
            },
        )
    }

    private const val PUSH_CONTENT_REMOTE_KEY = "push_content_config"
    private const val PUSH_GLOBAL_REMOTE_KEY = "push_global_config"
    private const val PUSH_POLICY_REMOTE_KEY = "push_policy_config"
}

private class ReelPerksPushCandidateSource(
    private val context: Context,
) : PushCandidateProvider, PushLifecycleListener {
    private val economyDao = EconomyDatabase.get(context).economyDao()
    private val activityStore = PushUserActivityStore(context)
    private val moneyEnabled by lazy { MoneyConfigLoader.load(context) }

    override fun onAppForegrounded(nowMillis: Long) {
        activityStore.ensureFirstOpened(nowMillis)
    }

    override fun onAppBackgrounded(nowMillis: Long) {
        activityStore.markInactiveFrom(nowMillis)
        RetentionAlarmDebugController.onAppBackgrounded(context, nowMillis)
    }

    override suspend fun evaluate(typeId: String, request: PushEvaluationRequest): PushCandidateResult {
        if (!moneyEnabled) return ineligible("money_feature_disabled")
        return when (typeId) {
            PushTypeIds.CHECK_IN -> checkInCandidate(request)
            PushTypeIds.WITHDRAW_SPRINT -> withdrawCandidate()
            PushTypeIds.TREASURE_CHEST -> treasureCandidate(request)
            PushTypeIds.NEW_EPISODES -> PushCandidate(
                localeTag = context.currentAppLanguage().pushLocale(),
            ).eligible()
            PushTypeIds.RETENTION -> retentionCandidate(request)
            else -> ineligible("unsupported_business_type")
        }
    }

    private suspend fun checkInCandidate(request: PushEvaluationRequest): PushCandidateResult {
        val today = Instant.ofEpochMilli(request.nowMillis)
            .atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        if (economyDao.getCheckIn()?.lastCheckInEpochDay == today) {
            return ineligible("check_in_already_completed")
        }

        val language = context.currentAppLanguage()
        val locale = language.pushLocale()
        if (!AppMarket.current().supportsSpecialWithdraw) {
            return PushCandidate(localeTag = locale).eligible()
        }

        val special = request.rules.child("specialWithdraw")
        val minAgeMillis = special.int("minAccountAgeDays", 2).coerceAtLeast(0) * DAY_MILLIS
        val firstOpenedAt = activityStore.firstOpenedAt()
        val oldEnough = firstOpenedAt > 0L && request.nowMillis - firstOpenedAt >= minAgeMillis
        val baseBalance = BalanceStore.get(context).currentAmount()
        // 特殊提现市场共用 BRL 等值门槛，避免把 100 误当成 100 美元或 100 印尼盾。
        val referenceBalanceBrl = baseBalance * AppMarket.BRAZIL.fallbackUsdRate
        val highBalance = referenceBalanceBrl >= special.double("minBalanceBrl", 100.0)
        return PushCandidate(
            variant = resolveSpecialCheckInCopyVariant(oldEnough, highBalance),
            localeTag = locale,
        ).eligible()
    }

    private suspend fun withdrawCandidate(): PushCandidateResult {
        val language = context.currentAppLanguage()
        val supportsSpecialWithdraw = AppMarket.current().supportsSpecialWithdraw
        if (!supportsSpecialWithdraw) return ineligible("withdraw_market_unsupported")
        val allTiers = WithdrawConfigManager.load(context, language).tiers
        if (allTiers.isEmpty()) return ineligible("withdraw_tier_config_empty")
        val lottery = LotteryStore.get(context).current()
        val checkIn = economyDao.getCheckIn()
        val maxStreak = (checkIn?.maxStreakCount ?: 0).coerceAtLeast(0)
        val withdrawalRecords = economyDao.observeWithdrawals().first()
        val withdrawn = withdrawalRecords
            .filter { it.status != WithdrawalStatus.FAILED.wire }
            .mapTo(mutableSetOf()) { it.amountCents }
        val progress = economyDao.getWithdrawWatchProgress().eligibleEpisodes

        return when (val resolution = resolveSpecialWithdrawTier(
            tiers = allTiers,
            supportsSpecialWithdraw = supportsSpecialWithdraw,
            watchedEpisodes = progress,
            maxCheckInStreak = maxStreak,
            lotteryDrawn = lottery.drawn,
            pendingLotteryWatchThreshold = lottery.pendingWatchThreshold,
            withdrawnCents = withdrawn,
            realPayoutCountsByTierId = realPayoutCountsByTierId(allTiers, withdrawalRecords),
        )) {
            is SpecialWithdrawTierResolution.Pending -> PushCandidate(
                arguments = mapOf(
                    "episodes" to resolution.remainingEpisodes.toString(),
                    "amount" to CurrencyFormatter(AppMarket.current()).formatTierAmount(resolution.tier),
                ),
                localeTag = language.pushLocale(),
            ).eligible()

            is SpecialWithdrawTierResolution.Ready -> {
                val waived = resolution.tier.lotteryGated &&
                    lottery.pendingWatchThreshold == 0
                val hasInactiveNextTier = allTiers.any {
                    it.isSpecial &&
                        it.amount > resolution.tier.amount &&
                        maxStreak >= it.threshold.revealCheckIn &&
                        it.lotteryGated &&
                        !lottery.drawn
                }
                ineligible(
                    when {
                        waived -> "withdraw_watch_requirement_waived"
                        hasInactiveNextTier -> "withdraw_next_watch_tier_not_activated"
                        else -> "withdraw_available_watch_requirements_completed"
                    },
                )
            }

            is SpecialWithdrawTierResolution.Unavailable -> ineligible(
                resolution.reason.pushReason(),
            )
        }
    }

    private fun SpecialWithdrawUnavailableReason.pushReason(): String = when (this) {
        SpecialWithdrawUnavailableReason.UNSUPPORTED_MARKET -> "withdraw_market_unsupported"
        SpecialWithdrawUnavailableReason.NO_SPECIAL_WATCH_TIER -> "withdraw_no_watch_tier"
        SpecialWithdrawUnavailableReason.REVEAL_CHECK_IN_NOT_MET -> "withdraw_reveal_check_in_not_met"
        SpecialWithdrawUnavailableReason.LOTTERY_NOT_ACTIVATED -> "withdraw_lottery_not_completed"
        SpecialWithdrawUnavailableReason.ALL_HIDDEN -> "withdraw_all_tiers_hidden"
        SpecialWithdrawUnavailableReason.UNLOCK_CHECK_IN_NOT_MET -> "withdraw_unlock_check_in_not_met"
        SpecialWithdrawUnavailableReason.CURRENT_TIERS_WITHDRAWN,
        SpecialWithdrawUnavailableReason.ALL_TIERS_WITHDRAWN,
        -> "withdraw_all_watch_tiers_withdrawn"
    }

    private suspend fun treasureCandidate(request: PushEvaluationRequest): PushCandidateResult {
        val config = CoinEconomyConfigManager.current() ?: return ineligible("treasure_config_unavailable")
        val state = RewardCenter.get(context).chestState(
            rewardBusinessDay(request.nowMillis), request.nowMillis, config.chestCooldownMillis,
        ).toUiState(config.chestDailyLimit, request.nowMillis)
        val requiresReady = request.rules.boolean("requireReady", true)
        val minRemaining = request.rules.int("minRemainingDraws", 1).coerceAtLeast(1)
        if (state.remainingDraws < minRemaining) {
            return ineligible("treasure_no_remaining_draws")
        }
        if (requiresReady && !state.isReady) {
            return ineligible("treasure_countdown_not_ready")
        }
        return PushCandidate(localeTag = context.currentAppLanguage().pushLocale()).eligible()
    }

    private fun retentionCandidate(request: PushEvaluationRequest): PushCandidateResult {
        if (request.source != PushTriggerSource.FCM) {
            return ineligible("retention_requires_fcm")
        }
        val inactiveFrom = activityStore.inactiveFrom()
        if (inactiveFrom <= 0L) return ineligible("retention_inactive_time_missing")
        if (request.nowMillis <= inactiveFrom) return ineligible("retention_clock_not_advanced")
        val elapsedHours = (request.nowMillis - inactiveFrom) / HOUR_MILLIS
        val hours24 = request.rules.long("hours24", 24L)
        val hours48 = request.rules.long("hours48", 48L)
        val stage = resolveRetentionStage(elapsedHours, hours24, hours48)
            ?: return ineligible("retention_threshold_not_reached")
        return PushCandidate(
            variant = stage.variant,
            trackingValues = mapOf("recall_stage" to stage.key),
            quotaKey = "retention_${stage.key}",
            onceKey = "retention:$inactiveFrom:${stage.key}",
            localeTag = context.currentAppLanguage().pushLocale(),
        ).eligible()
    }

    private fun AppLanguage.pushLocale(): String = tag

    private companion object {
        const val HOUR_MILLIS = 60L * 60L * 1_000L
        const val DAY_MILLIS = 24L * HOUR_MILLIS
    }
}

private fun PushCandidate.eligible(): PushCandidateResult = PushCandidateResult.Eligible(this)

private fun ineligible(reason: String): PushCandidateResult = PushCandidateResult.Ineligible(reason)

internal data class RetentionStage(val variant: String, val key: String)

// 保留已有 variant ID，兼容线上推送文案与埋点；适用于所有特殊提现市场。
internal fun resolveSpecialCheckInCopyVariant(
    oldEnough: Boolean,
    highBalance: Boolean,
): String = if (oldEnough || highBalance) "br_high_balance" else "default"

internal fun resolveRetentionStage(
    elapsedHours: Long,
    hours24: Long,
    hours48: Long,
): RetentionStage? = when {
    elapsedHours >= hours48 -> RetentionStage("inactive_48h", "48h")
    elapsedHours >= hours24 -> RetentionStage("inactive_24h", "24h")
    else -> null
}

private class PushUserActivityStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun ensureFirstOpened(nowMillis: Long) {
        if (prefs.getLong(KEY_FIRST_OPENED_AT, 0L) > 0L) return
        prefs.edit().putLong(KEY_FIRST_OPENED_AT, nowMillis).apply()
    }

    fun firstOpenedAt(): Long = prefs.getLong(KEY_FIRST_OPENED_AT, 0L)

    fun markInactiveFrom(nowMillis: Long) {
        prefs.edit().putLong(KEY_INACTIVE_FROM, nowMillis).apply()
    }

    fun inactiveFrom(): Long = prefs.getLong(KEY_INACTIVE_FROM, 0L)

    private companion object {
        const val PREFS = "push_user_activity"
        const val KEY_FIRST_OPENED_AT = "first_opened_at"
        const val KEY_INACTIVE_FROM = "inactive_from"
    }
}
