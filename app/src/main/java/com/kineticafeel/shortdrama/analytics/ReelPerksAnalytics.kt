package com.kineticafeel.shortdrama.analytics

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.economy.PlaybackReportEntity
import net.corekit.core.report.ReportDataManager
import net.corekit.metrics.data.PlaybackEventProperties
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import com.kineticafeel.shortdrama.ui.screens.withdraw.PaymentAccount

object ReelPerksAnalytics {
    @Volatile
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    object Page {
        const val SPLASH = "splash"
        const val DISCOVER = "discover"
        const val FOR_YOU = "for_you"
        const val TASKS = "tasks"
        const val PROFILE = "profile"
        const val PLAYER = "player"
        const val DRAMA_DETAIL = "drama_detail"
        const val SEARCH = "search"
        const val DRAMA_LIST = "drama_list"
        const val WITHDRAW = "withdraw"
        const val WITHDRAW_RECORDS = "withdraw_records"
        const val UNINSTALL_RETENTION = "uninstall_retention"
        const val UNINSTALL_REASONS = "uninstall_reasons"
        const val PRIVACY_POLICY = "privacy_policy"
    }

    object ListKind {
        const val HISTORY = "history"
        const val FAVORITES = "favorites"
        const val LIKES = "likes"
    }

    object LaunchSource {
        const val ICON = "icon"
        const val SHORTCUT_HISTORY = "shortcut_history"
        const val SHORTCUT_FAVORITES = "shortcut_favorites"
        const val SHORTCUT_LIKES = "shortcut_likes"
        const val UNINSTALL = "uninstall"
        const val PUSH = "push"
        const val DEEPLINK = "deeplink"
    }

    internal object UninstallEvent {
        const val SHORTCUT_CLICK = "uninstall_shortcut_click"
        const val RETAIN_BUTTON_CLICK = "uninstall_retain_btn_click"
        const val RETAIN_LOGIC_SHOW = "uninstall_retain_logic_show"
        const val REASON_BUTTON_CLICK = "uninstall_reason_btn_click"
    }

    internal object UninstallProperty {
        const val CLICK_BUTTON = "click_btn"
        const val LOGIC_TYPE = "logic_type"
    }

    object UninstallRetainButton {
        const val WITHDRAW_NOW = "btn_withdraw"
        const val UNINSTALL_ANYWAY = "btn_uninstall"
    }

    object UninstallReasonButton {
        const val CONTINUE_UNINSTALL = "btn_confirm_uninstall"
        const val KEEP_APP = "btn_keep"
    }

    object ContentType {
        const val BANNER = "banner"
        const val CARD = "card"
        const val SEARCH_RESULT = "search_result"
        const val RECOMMEND = "recommend"
        const val HISTORY_ITEM = "history_item"
        const val DETAIL_EPISODE = "detail_episode"
    }

    object PlaySource {
        const val BANNER = "banner"
        const val CARD = "card"
        const val SEARCH = "search"
        const val RECOMMEND = "recommend"
        const val DETAIL = "detail"
        const val FOR_YOU = "for_you"
        const val AUTO_NEXT = "auto_next"
        const val UNINSTALL = "uninstall"
        const val FLOATING_REMINDER = "floating_reminder"
    }

    object SwitchMethod {
        const val SWIPE = "swipe"
        const val PANEL = "panel"
        const val AUTO_NEXT = "auto_next"
    }

    object RewardSource {
        const val DAILY_TASK = "daily_task"
        const val TREASURE_CHEST = "treasure_chest"
        const val DRAMA_RING = "drama_ring"
        const val CHECK_IN = "check_in"
        const val LOTTERY = "lottery"
        const val NEW_USER = "new_user"
    }

    object RewardTaskId {
        const val PUSH_PERMISSION = "push_permission"
        const val FLOATING_PERMISSION = "floating_permission"
    }

    object CheckInType {
        const val CASH = "cash"
        const val UNLOCK = "unlock"
    }

    object CheckInTrigger {
        const val ENTER_TASKS = "enter_tasks"
        const val APP_RESUME = "app_resume"
    }

    /** 签到提醒弹框点「Check in now」后的去向。 */
    object CheckInReminderAction {
        /** 未签 → 走「广告 → 签到」。 */
        const val CHECK_IN = "check_in"
        /** 今天已签的是抽奖日但未抽过 → 重开抽奖。 */
        const val REOPEN_LOTTERY = "reopen_lottery"
    }

    /** 签到提醒弹框的关闭方式。 */
    object CheckInReminderDismiss {
        /** 点关闭 X / 返回键。 */
        const val CLOSE = "close"
    }

    object LotterySource {
        const val CHECK_IN_DAY2 = "check_in_day2"
        const val CHECK_IN_DAY7 = "check_in_day7"
        const val DEV_REPLAY = "dev_replay"
    }

    object LotteryResult {
        const val WIN = "win"
        const val LOSE = "lose"
    }

    object WithdrawGateResult {
        const val PASS = "pass"
        const val BLOCKED_WATCH = "blocked_watch"
        const val BLOCKED_CHECKIN = "blocked_checkin"
        const val BLOCKED_POST_WATCH_CHECKIN = "blocked_post_watch_checkin"
        const val BLOCKED_BALANCE = "blocked_balance"
        const val BLOCKED_LIFETIME_LIMIT = "blocked_lifetime_limit"
    }

    object WithdrawStatus {
        const val SUCCESS = "success"
        const val FAIL = "fail"
    }

    object RewardPopupTriggerMode {
        const val CLOSE = "close"
        const val CYCLE_N = "cycle_n"
        const val EVERY_TIME = "every_time"
    }

    object RewardPopupClaimTriggerType {
        const val USER_CLICK = "user_click"
        const val COUNTDOWN_AUTO = "countdown_auto"
    }

    object ExitInterceptScene {
        const val BR_DAY1_100_UNMET = "br_day1_100_unmet"
        const val BR_DAY1_01_UNMET = "br_day1_01_unmet"
        const val BR_DAY1_01_MET = "br_day1_01_met"
        const val BR_DAY2PLUS_THRESHOLD_UNMET = "br_day2plus_threshold_unmet"
        const val BR_DAY2PLUS_THRESHOLD_MET = "br_day2plus_threshold_met"
        const val NON_BR_CHECKIN_UNCLAIMED = "non_br_checkin_unclaimed"
        const val NON_BR_CHEST_UNCLAIMED = "non_br_chest_unclaimed"
        const val NON_BR_TASK_INCOMPLETE = "non_br_task_incomplete"
    }

    object ExitInterceptAction {
        const val EXIT = "exit"
        const val WATCH_DRAMA = "watch_drama"
        const val WITHDRAW_NOW = "withdraw_now"
        const val GO_TASK = "go_task"
        const val CLAIM_TREASURE = "claim_treasure"
    }

    private fun report(eventName: String, values: Map<String, Any?> = emptyMap()) {
        val filtered = linkedMapOf<String, Any>()
        values.forEach { (key, value) ->
            if (value != null) filtered[key] = value
        }
        runCatching {
            // 上报时读取持久化语言，切语言及后台冷启动不依赖页面同步。
            val language = appContext?.currentAppLanguage() ?: AppLanguage.fromDeviceLocale()
            ReportDataManager.reportData(eventName, regionalAnalyticsValues(eventName, filtered, language, com.kineticafeel.shortdrama.config.AppMarket.current()))
        }
    }

    internal fun floatingTracking(eventName: String, values: Map<String, Any>) = report(eventName, values)

    internal fun walletEvent(eventName: String, values: Map<String, Any?>) = report(eventName, values)

    fun pushTracking(eventName: String, values: Map<String, Any>) = report(eventName, values)

    fun appLaunch(isFirstLaunch: Boolean, launchSource: String) =
        report(
            "app_launch",
            mapOf(
                "is_first_launch" to isFirstLaunch,
                "launch_source" to launchSource,
            ),
        )

    fun appLaunch(context: Context, launchSource: String) {
        val preferences = context.getSharedPreferences("cashdrama_analytics", Context.MODE_PRIVATE)
        val isFirstLaunch = !preferences.getBoolean("app_launch_reported", false)
        if (isFirstLaunch) {
            preferences.edit().putBoolean("app_launch_reported", true).apply()
        }
        appLaunch(isFirstLaunch = isFirstLaunch, launchSource = launchSource)
    }

    fun newUserRewardGrant(coins: Long) =
        report("new_user_reward_grant", mapOf("amount" to coins, "currency" to "COIN"))

    fun pageShow(pageName: String, listKind: String? = null, source: String? = null) =
        report(
            "page_show",
            mapOf(
                "page_name" to pageName,
                "list_kind" to listKind,
                "source" to source,
            ),
        )

    fun pageLeave(pageName: String, durationMs: Long) =
        report(
            "page_leave",
            mapOf(
                "page_name" to pageName,
                "duration_ms" to durationMs,
            ),
        )

    fun contentClick(
        dramaId: String,
        contentType: String,
        sourcePage: String,
        position: Int,
    ) = reportContent("content_click", dramaId, contentType, sourcePage, position)

    fun contentImpression(
        dramaId: String,
        contentType: String,
        sourcePage: String,
        position: Int,
    ) = reportContent("content_impression", dramaId, contentType, sourcePage, position)

    private fun reportContent(
        eventName: String,
        dramaId: String,
        contentType: String,
        sourcePage: String,
        position: Int,
    ) = report(
        eventName,
        mapOf(
            "drama_id" to dramaId,
            "content_type" to contentType,
            "source_page" to sourcePage,
            "position" to position,
        ),
    )

    fun tabSwitch(tabName: String, fromTab: String) =
        report(
            "tab_switch",
            mapOf(
                "tab_name" to tabName,
                "from_tab" to fromTab,
            ),
        )

    fun searchStart(source: String) =
        report("search_start", mapOf("source" to source))

    fun searchSubmit(keyword: String, keywordSource: String, resultCount: Int) =
        report(
            "search_submit",
            mapOf(
                "keyword" to keyword,
                "keyword_source" to keywordSource,
                "result_count" to resultCount,
                "has_result" to (resultCount > 0),
            ),
        )

    fun favoriteToggle(dramaId: String, isFavorited: Boolean, sourcePage: String) =
        report(
            "favorite_toggle",
            mapOf(
                "drama_id" to dramaId,
                "is_favorited" to isFavorited,
                "source_page" to sourcePage,
            ),
        )

    fun likeToggle(dramaId: String, isLiked: Boolean, sourcePage: String) =
        report(
            "like_toggle",
            mapOf(
                "drama_id" to dramaId,
                "is_liked" to isLiked,
                "source_page" to sourcePage,
            ),
        )

    fun forYouSwipe(toDramaId: String, direction: String) =
        report(
            "for_you_swipe",
            mapOf(
                "to_drama_id" to toDramaId,
                "direction" to direction,
            ),
        )

    fun languageChange(fromLang: String, toLang: String) =
        report(
            "language_change",
            mapOf(
                "from_lang" to fromLang,
                "to_lang" to toLang,
            ),
        )

    fun videoPlayStart(
        dramaId: String,
        episodeIndex: Int,
        source: String,
        isFirstEpisode: Boolean,
    ) = report(
        "video_play_start",
        mapOf(
            "drama_id" to dramaId,
            "episode_index" to episodeIndex,
            "source" to source,
            "is_first_episode" to isFirstEpisode,
        ),
    )

    /**
     * 用公共上报链路分发有效观看和完播。使用达标时的地区属性，并为数数保留原始时间及首发去重 ID。
     * 只清除 SDK 已接收的标记。单端补发仍通过公共分发入口。
     */
    internal fun reportPlayback(report: PlaybackReportEntity, installationId: String): PlaybackReportEntity {
        if (!ReportDataManager.isInitialized()) return report
        val language = report.languageTag?.let(AppLanguage::fromTag) ?: AppLanguage.fromDeviceLocale()
        val properties = regionalAnalyticsValues(report.eventName, playbackAnalyticsProperties(report),
            language, AppMarket.fromCountry(report.marketKey))
        val event = PlaybackEventProperties(
            properties, playbackAnalyticsDeduplicationId(installationId, report.id), report.createdAtMillis,
        )
        when {
            report.thinkingPending && report.firebasePending -> ReportDataManager.reportData(report.eventName, event)
            report.thinkingPending -> ReportDataManager.reportDataByName("ThinkingData", report.eventName, event)
            report.firebasePending -> ReportDataManager.reportDataByName("Firebase", report.eventName, event)
        }
        return report.copy(
            thinkingPending = report.thinkingPending && !event.thinkingAccepted,
            firebasePending = report.firebasePending && !event.firebaseAccepted,
        )
    }

    fun rewardPopupShow(
        popTriggerMode: String,
        cycleUnclaimNum: Int?,
        cycleConfigN: Int?,
    ) = report(
        "reward_pop_show",
        mapOf(
            "pop_trigger_mode" to popTriggerMode,
            "cycle_unclaim_num" to cycleUnclaimNum,
            "cycle_config_n" to cycleConfigN,
        ),
    )

    fun rewardPopupClaimClick(
        popTriggerMode: String,
        countdownRemain: Int,
        clickTriggerType: String,
    ) = report(
        "reward_pop_claim_click",
        mapOf(
            "pop_trigger_mode" to popTriggerMode,
            "countdown_remain" to countdownRemain,
            "click_trigger_type" to clickTriggerType,
        ),
    )

    fun exitInterceptShow(interceptScene: String) = report(
        "exit_intercept_show",
        mapOf("intercept_scene" to interceptScene),
    )

    fun exitInterceptActionClick(actionType: String) = report(
        "exit_intercept_action_click",
        mapOf("action_type" to actionType),
    )

    fun uninstallShortcutClick() = report(UninstallEvent.SHORTCUT_CLICK)

    fun uninstallRetainButtonClick(clickButton: String) = report(
        UninstallEvent.RETAIN_BUTTON_CLICK,
        mapOf(UninstallProperty.CLICK_BUTTON to clickButton),
    )

    fun uninstallRetainLogicShow(logicType: String) = report(
        UninstallEvent.RETAIN_LOGIC_SHOW,
        mapOf(UninstallProperty.LOGIC_TYPE to logicType),
    )

    fun uninstallReasonButtonClick(clickButton: String) = report(
        UninstallEvent.REASON_BUTTON_CLICK,
        mapOf(UninstallProperty.CLICK_BUTTON to clickButton),
    )

    fun uninstallReasonSelect(reason: String) =
        report("uninstall_reason_select", mapOf("reason" to reason))

    fun uninstallAdFinished(stage: String, result: String) =
        report("uninstall_ad_finished", mapOf("stage" to stage, "result" to result))

    fun episodeSwitch(
        dramaId: String,
        fromEpisode: Int,
        toEpisode: Int,
        switchMethod: String,
    ) = report(
        "episode_switch",
        mapOf(
            "drama_id" to dramaId,
            "from_episode" to fromEpisode,
            "to_episode" to toEpisode,
            "switch_method" to switchMethod,
        ),
    )

    fun episodeUnlock(dramaId: String, episodeIndex: Int) =
        report(
            "episode_unlock",
            mapOf(
                "drama_id" to dramaId,
                "episode_index" to episodeIndex,
            ),
        )

    internal fun videoCachePerformance(values: Map<String, Any>) =
        report("video_cache_performance", values)

    fun videoPlayError(
        dramaId: String,
        episodeIndex: Int,
        errorType: String,
        retryCount: Int,
    ) = report(
        "video_play_error",
        mapOf(
            "drama_id" to dramaId,
            "episode_index" to episodeIndex,
            "error_type" to errorType,
            "retry_count" to retryCount,
        ),
    )

    fun playbackBackHome(returnCount: Long, sessionId: String) =
        report(
            "playback_back_home",
            mapOf(
                "return_count" to returnCount,
                "session_id" to sessionId,
            ),
        )

    fun interstitialTrigger(returnCount: Long, interval: Int, sessionId: String) =
        report(
            "interstitial_trigger",
            mapOf(
                "return_count" to returnCount,
                "interval" to interval,
                "session_id" to sessionId,
            ),
        )

    fun checkIn(day: Int, checkInType: String, amount: Double, streak: Int, trigger: String) =
        report(
            "check_in",
            mapOf(
                "day" to day,
                "check_in_type" to checkInType,
                "amount" to amount,
                "streak" to streak,
                "trigger" to trigger,
            ),
        )

    /** 签到提醒弹框曝光。[claimableDay] 今天点签到会命中的那天；[isDrawDay] 该天是否为抽奖日。 */
    fun checkInReminderShow(claimableDay: Int, streak: Int, isDrawDay: Boolean, trigger: String) =
        report(
            "check_in_reminder_show",
            mapOf(
                "claimable_day" to claimableDay,
                "streak" to streak,
                "is_draw_day" to isDrawDay,
                "trigger" to trigger,
            ),
        )

    /** 签到提醒弹框点「Check in now」。[action] 见 [CheckInReminderAction]（签到 / 重开抽奖）。 */
    fun checkInReminderClick(action: String, claimableDay: Int, streak: Int, trigger: String) =
        report(
            "check_in_reminder_click",
            mapOf(
                "action" to action,
                "claimable_day" to claimableDay,
                "streak" to streak,
                "trigger" to trigger,
            ),
        )

    /** 签到提醒弹框关闭。[dismissMethod] 见 [CheckInReminderDismiss]。 */
    fun checkInReminderDismiss(claimableDay: Int, streak: Int, dismissMethod: String) =
        report(
            "check_in_reminder_dismiss",
            mapOf(
                "claimable_day" to claimableDay,
                "streak" to streak,
                "dismiss_method" to dismissMethod,
            ),
        )

    fun lotterySpin(source: String, result: String, prizeAmount: Double) =
        report(
            "lottery_spin",
            mapOf(
                "source" to source,
                "result" to result,
                "prize_amount" to prizeAmount,
            ),
        )

    fun rewardClaim(
        rewardSource: String,
        amount: Double,
        balanceAfter: Double,
        withAd: Boolean,
        taskId: String? = null,
    ) = report(
        "reward_claim",
        mapOf(
            "reward_source" to rewardSource,
            "amount" to amount,
            "balance_after" to balanceAfter,
            "with_ad" to withAd,
            "task_id" to taskId,
        ),
    )

    internal fun withdrawTierView(event: WithdrawTierViewEvent) =
        report("withdraw_tier_view", event.values())

    fun withdrawTierSelect(tierId: String, tierAmount: Double, isSpecial: Boolean) =
        report(
            "withdraw_tier_select",
            mapOf(
                "tier_id" to tierId,
                "tier_amount" to tierAmount,
                "is_special" to isSpecial,
            ),
        )

    fun paymentAccountBind(account: PaymentAccount, isEdit: Boolean) =
        report(
            // 保留事件名和 key_type 口径，兼容已有报表。
            "pix_account_bind",
            paymentAccountAnalyticsValues(account, isEdit),
        )

    internal fun emailVerification(event: EmailVerificationEvent) =
        report("payment_email_verification", event.values())

    fun withdrawSubmit(tierId: String, amount: Double, balance: Double, gateResult: String, paymentMethod: String) =
        report(
            "withdraw_submit",
            mapOf(
                "tier_id" to tierId,
                "amount" to amount,
                "balance" to balance,
                "gate_result" to gateResult,
                "payment_method" to paymentMethod,
            ),
        )

    fun withdrawConfirm(tierId: String, amount: Double, isRealPayout: Boolean, paymentMethod: String) =
        report(
            "withdraw_confirm",
            mapOf(
                "tier_id" to tierId,
                "amount" to amount,
                "is_real_payout" to isRealPayout,
                "payment_method" to paymentMethod,
            ),
        )

    fun withdrawResult(
        tierId: String,
        amount: Double,
        status: String,
        isRealPayout: Boolean,
        adRevenueBalance: Double,
        balanceAfter: Double,
        paymentMethod: String,
        capHit: Boolean,
        errorCode: String? = null,
    ) = report(
        "withdraw_result",
        mapOf(
            "tier_id" to tierId,
            "amount" to amount,
            "status" to status,
            "payment_method" to paymentMethod,
            "is_real_payout" to isRealPayout,
            "cap_hit" to capHit,
            "ad_revenue_balance" to adRevenueBalance,
            "balance_after" to balanceAfter,
            "error_code" to errorCode,
        ),
    )
}

@Composable
fun TrackReelPerksPage(
    pageName: String,
    visible: Boolean = true,
    listKind: String? = null,
    source: String? = null,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentVisible by rememberUpdatedState(visible)
    var startedAt by remember(pageName, listKind, source) { mutableStateOf<Long?>(null) }

    fun show() {
        if (startedAt != null) return
        startedAt = System.currentTimeMillis()
        ReelPerksAnalytics.pageShow(pageName = pageName, listKind = listKind, source = source)
    }

    fun leave() {
        val start = startedAt ?: return
        startedAt = null
        ReelPerksAnalytics.pageLeave(
            pageName = pageName,
            durationMs = (System.currentTimeMillis() - start).coerceAtLeast(0L),
        )
    }

    LaunchedEffect(visible, pageName, listKind, source) {
        if (visible) show() else leave()
    }

    DisposableEffect(lifecycleOwner, pageName, listKind, source) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (currentVisible) show()
                Lifecycle.Event.ON_STOP -> leave()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            leave()
        }
    }
}
