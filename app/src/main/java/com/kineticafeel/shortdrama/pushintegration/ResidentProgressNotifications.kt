package com.kineticafeel.shortdrama.pushintegration

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.graphics.Color
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.kineticafeel.push.ResidentNotifications
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.MoneyConfigLoader
import com.kineticafeel.shortdrama.config.ResidentNotificationConfig
import com.kineticafeel.shortdrama.config.ResidentNotificationMode
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.data.CurrencyFormatter
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import com.kineticafeel.shortdrama.ui.components.BalanceTipController
import com.kineticafeel.shortdrama.ui.components.balanceTipMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import net.corekit.core.controller.ChannelUserController
import net.corekit.core.log.CoreLogger

internal fun canShowResidentProgress(
    mode: ResidentNotificationMode, paid: Boolean, moneyEnabled: Boolean,
): Boolean = mode == ResidentNotificationMode.B && paid && moneyEnabled

/** App-process observer: attribution and economic updates work even before home or in background.
 * Eligible B notifications own the shared foreground service independently of playback.
 */
object ResidentProgressNotifications {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val revision = MutableStateFlow(0)
    private var installed = false
    // SharedPreferences keeps weak references; retain the listener for the process lifetime.
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    fun refresh() { revision.value++ }

    fun install(application: Application) {
        if (installed) return
        installed = true
        application.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(settingsListener)
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    // Repost even if data is unchanged or Android removed the previous notification.
                    CoreLogger.d("ResidentNotification: B background; recheck mode/channel/money/permission")
                    refresh()
                }
                Lifecycle.Event.ON_RESUME -> refresh()
                else -> Unit
            }
        })
        scope.launch {
            combine(ResidentNotificationConfig.mode, DramaContentChannelController.channel, revision) { mode, channel, _ ->
                mode to channel
            }.collectResidentUpdates(onFailure = { error ->
                CoreLogger.w("ResidentNotification: B update failed; retry on next refresh", error)
                ResidentNotifications.hideProgress(application)
            }) { (mode, channel) ->
                // Keep all fallible business reads inside the recoverable update, not upstream
                // of collectLatest, so an error cannot permanently terminate the observer.
                val eligible = canShowResidentProgress(mode,
                    channel == ChannelUserController.UserChannelType.PAID, MoneyConfigLoader.load(application))
                if (ResidentNotificationConfig.mode.value != ResidentNotificationMode.A) {
                    ResidentNotifications.endPlaybackSession(application)
                }
                if (!eligible) {
                    ResidentNotifications.hideProgress(application)
                    CoreLogger.d("ResidentNotification: B hidden; mode=${ResidentNotificationConfig.mode.value} channel=${DramaContentChannelController.currentChannel()} moneyEnabled=${MoneyConfigLoader.load(application)}")
                    return@collectResidentUpdates
                }
                val language = application.currentAppLanguage()
                val localized = application.appLocalizedContext(language)
                val market = AppMarket.current(language)
                val currency = CurrencyFormatter(market)
                val controller = BalanceTipController(
                    BalanceStore.get(application), EconomyDatabase.get(application).economyDao(),
                    LotteryStore.get(application), WithdrawConfigManager.load(application, language).tiers,
                ).apply { supportsSpecialWithdraw = market.supportsSpecialWithdraw }
                coroutineScope {
                    launch { controller.observe() }
                    launch {
                        WithdrawConfigManager.configFlow(application, language).collect { controller.updateWithdrawTiers(it.tiers) }
                    }
                    snapshotFlow {
                        val ready = if (controller.supportsSpecialWithdraw) controller.specialTierResolution != null
                            else controller.balance != null
                        ready to residentProgressPresentation(controller, localized, currency)
                    }.collect { (ready, presentation) ->
                        // Lifecycle refresh rebuilds the observer. Keep an existing B service
                        // while its initial database reads finish, especially after ON_STOP.
                        if (!ready) return@collect
                        if (presentation == null) ResidentNotifications.hideProgress(application)
                        else ResidentNotifications.showProgress(application,
                            localized.getString(R.string.resident_progress_title), presentation.highlightedText(),
                            ResidentNotificationRouting.pendingIntent(application, ResidentAction.OPEN_APP,
                                title = localized.getString(R.string.resident_progress_title), text = presentation.highlightedText().toString()), presentation.progress)
                        CoreLogger.d("ResidentNotification: B market=${market.key} canPost=${ResidentNotifications.canPost(application, false)} presentation=$presentation")
                    }
                }
            }
        }
    }
}

internal data class ResidentProgressPresentation(val message: AnnotatedString, val progress: Int) {
    fun highlightedText(): CharSequence = SpannableString(message.text).apply {
        message.spanStyles.forEach { range ->
            setSpan(ForegroundColorSpan(0xFFFF3D68.toInt()), range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}

internal fun residentProgressFraction(current: Double, target: Double): Int =
    if (!current.isFinite() || !target.isFinite() || target <= 0) 0
    else (current / target * 1000).toInt().coerceIn(0, 1000)

private fun residentProgressPresentation(
    controller: BalanceTipController, context: Context, currency: CurrencyFormatter,
): ResidentProgressPresentation? {
    val message = balanceTipMessage(controller, context, currency::formatCompact) ?: return null
    val resolution = controller.specialTierResolution
    val progress = if (controller.supportsSpecialWithdraw) {
        when (resolution) {
            is SpecialWithdrawTierResolution.Pending -> residentProgressFraction(
                controller.watchedEpisodes.toDouble(),
                controller.watchedEpisodes.toDouble() + resolution.remainingEpisodes,
            )
            is SpecialWithdrawTierResolution.Ready -> 1000
            else -> 0
        }
    } else residentProgressFraction(controller.balance ?: 0.0, controller.targetAmount)
    // Reuse the localized player prompt with the same tier selected by the home bubble.
    val text = if (controller.supportsSpecialWithdraw && resolution is SpecialWithdrawTierResolution.Pending) {
        residentPendingProgressMessage(resolution, currency) { count, amount ->
            context.getString(R.string.player_withdraw_hint_need, count, amount)
        }
    } else message
    return ResidentProgressPresentation(text, progress)
}

/** Keep the selected tier intact so fixed regional prices cannot be lost to base-amount conversion. */
internal fun residentPendingProgressMessage(
    resolution: SpecialWithdrawTierResolution.Pending,
    currency: CurrencyFormatter,
    message: (Int, String) -> String,
): AnnotatedString {
    val amount = currency.formatTierAmount(resolution.tier)
    val count = resolution.remainingEpisodes.toString()
    val full = message(resolution.remainingEpisodes, amount)
    return buildAnnotatedString {
        append(full)
        val accent = SpanStyle(color = Color(0xFFFF3D68))
        val amountStart = full.indexOf(amount)
        if (amountStart >= 0) addStyle(accent, amountStart, amountStart + amount.length)
        val countStart = full.indexOf(count).let { first ->
            if (amountStart >= 0 && first in amountStart until amountStart + amount.length)
                full.indexOf(count, amountStart + amount.length) else first
        }
        if (countStart >= 0) addStyle(accent, countStart, countStart + count.length)
    }
}
