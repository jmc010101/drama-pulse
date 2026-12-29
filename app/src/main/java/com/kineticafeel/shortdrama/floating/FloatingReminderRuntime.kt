package com.kineticafeel.shortdrama.floating

import android.app.AlarmManager
import android.app.Application
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.FloatingRemindersConfig
import com.kineticafeel.shortdrama.config.ResidentNotificationConfig
import com.kineticafeel.shortdrama.config.ResidentNotificationMode
import com.kineticafeel.shortdrama.data.db.AppDatabase
import com.kineticafeel.shortdrama.launcher.LauncherShortcuts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger
import java.util.UUID

/** Process-lifetime implementation owned by FloatingPermissionController, not by an Activity. */
internal class FloatingReminderRuntime(private val app: Application) {
    private val prefs = app.getSharedPreferences("floating_reminder_runtime", Context.MODE_PRIVATE)
    private val analytics = FloatingAnalytics()
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lifecycle = ProcessLifecycleOwner.get().lifecycle
    private var loading: Job? = null
    private var lastWaitReason: String? = null
    private var window: FloatingReminderWindow? = null
    private var sessionEnabled: Boolean? = null
    private val background = FloatingReminderBackgroundState(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    private val foreground get() = background.foreground
    private val inPip get() = background.inPip
    private var plan: FloatingReminderTriggerState
        get() = FloatingReminderTriggerState(
            dueAt = prefs.getLong("due_at", 0),
            alarmReceived = prefs.getBoolean("alarm_received", false),
            scheduleId = prefs.getString("schedule_id", "").orEmpty(),
            reminderId = prefs.getString("reminder_id", "").orEmpty(),
            backgroundAt = prefs.getLong("background_at", 0),
            eligibleAt = prefs.getLong("eligible_at", 0),
            lastReportedStage = prefs.getString("last_reported_stage", "").orEmpty(),
        )
        set(value) {
            prefs.edit().putLong("due_at", value.dueAt)
                .putBoolean("alarm_received", value.alarmReceived)
                .putString("schedule_id", value.scheduleId)
                .putString("reminder_id", value.reminderId)
                .putLong("background_at", value.backgroundAt)
                .putLong("eligible_at", value.eligibleAt)
                .putString("last_reported_stage", value.lastReportedStage)
                .apply()
        }
    private val dueAt: Long get() = plan.dueAt
    private var cooldown: FloatingReminderCooldown
        get() = FloatingReminderCooldown(prefs.getInt("dismissals", 0), prefs.getLong("cooldown_until", 0))
        set(value) { prefs.edit().putInt("dismissals", value.dismissals).putLong("cooldown_until", value.until).apply() }

    init {
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { background.onStart(); cancelPlan(FloatingScheduleReason.APP_FOREGROUND) }
                Lifecycle.Event.ON_STOP -> {
                    background.onStop(System.currentTimeMillis(), SystemClock.elapsedRealtime())
                    schedulePendingBackground()
                }
                else -> Unit
            }
        })
        // Screen/unlock events only recheck a plan whose alarm has already fired.
        // No new unlock is required if the screen is already on and unlocked at alarm delivery.
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> hide()
                    else -> checkDue(source = intent.action.orEmpty())
                }
            }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            ResidentNotificationConfig.mode.collect {
                if (it == ResidentNotificationMode.A) cancelPlan(FloatingScheduleReason.PLAYBACK_MODE)
            }
        }
    }

    fun configure(enabled: Boolean) {
        sessionEnabled = enabled
        if (!enabled) cancelPlan(FloatingScheduleReason.FEATURE_DISABLED)
    }

    fun updatePip(active: Boolean) {
        if (inPip == active) return
        background.updatePip(active)
        if (active) cancelPlan(FloatingScheduleReason.PIP_ENABLED)
        else schedulePendingBackground()
    }

    private fun schedulePendingBackground() {
        background.takeReadyStart()?.let { schedule(it) }
    }

    private data class Eligibility(val allowed: Boolean, val reasons: String, val cancellationReason: FloatingScheduleReason?)

    private fun eligibility(): Eligibility {
        val enabled = sessionEnabled ?: FloatingRemindersConfig.currentEnabled
        val permission = Settings.canDrawOverlays(app)
        val mode = ResidentNotificationConfig.mode.value
        val allowed = floatingReminderEligible(enabled, permission, inPip, mode == ResidentNotificationMode.A)
        val reasons = buildList {
            if (!enabled) add("在线开关关闭")
            if (!permission) add("未授权悬浮窗")
            if (inPip) add("正在画中画中")
            if (mode == ResidentNotificationMode.A) add("常驻通知为播放模式")
        }
        return Eligibility(allowed, reasons.joinToString("、"), when {
            !permission -> FloatingScheduleReason.PERMISSION_REVOKED
            !enabled -> FloatingScheduleReason.FEATURE_DISABLED
            inPip -> FloatingScheduleReason.PIP_ENABLED
            mode == ResidentNotificationMode.A -> FloatingScheduleReason.PLAYBACK_MODE
            else -> null
        })
    }

    private fun schedule(start: FloatingReminderBackgroundState.Start) {
        cancelPlan(FloatingScheduleReason.PLAN_REPLACED)
        lastWaitReason = null
        val eligibility = eligibility()
        if (!eligibility.allowed) {
            log("切后台：满足条件=false，未设置闹钟，原因=${eligibility.reasons}")
            return
        }
        val backgroundAt = start.wallTime
        val cooldownRemaining = (cooldown.until - backgroundAt).coerceAtLeast(0)
        val delay = maxOf(delayMillis(), cooldownRemaining)
        plan = FloatingReminderTriggerState(
            dueAt = start.elapsedTime + delay,
            scheduleId = UUID.randomUUID().toString(), reminderId = UUID.randomUUID().toString(),
            backgroundAt = backgroundAt, eligibleAt = backgroundAt + delay,
        )
        val alarmType = arm(dueAt)
        analytics.schedule(plan, "set", FloatingScheduleReason.APP_BACKGROUND, alarmType != AlarmType.FAILED)
        if (alarmType == AlarmType.FAILED) plan = FloatingReminderTriggerState()
        log("切后台：满足条件=true，闹钟=${alarmType.label}，延时=${formatLogDuration(delay)}，剩余冷却=${formatLogDuration(cooldownRemaining)}")
    }

    private fun operation(): PendingIntent = PendingIntent.getBroadcast(app, 68461027,
        Intent(app, FloatingReminderAlarmReceiver::class.java).putExtra(FLOATING_ALARM_PLAN_EXTRA, dueAt),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private enum class AlarmType(val label: String) { EXACT("精准"), INEXACT("非精准"), FAILED("设置失败") }

    private fun arm(at: Long, wakeup: Boolean = true): AlarmType {
        val type = if (wakeup) AlarmManager.ELAPSED_REALTIME_WAKEUP else AlarmManager.ELAPSED_REALTIME
        try {
            val exactAllowed = canScheduleExact()
            if (exactAllowed) {
                try {
                    if (wakeup) alarms.setExactAndAllowWhileIdle(type, at, operation())
                    else alarms.setExact(type, at, operation())
                    return AlarmType.EXACT
                } catch (error: SecurityException) {
                    CoreLogger.w("FloatingReminder: 精准闹钟权限发生变化，降级为非精准闹钟", error)
                }
            }
            if (wakeup) alarms.setAndAllowWhileIdle(type, at, operation())
            else alarms.set(type, at, operation())
            return AlarmType.INEXACT
        } catch (error: Exception) {
            CoreLogger.w("FloatingReminder: 设置闹钟失败", error)
            return AlarmType.FAILED
        }
    }

    fun checkDue(source: String = "manual", alarmDueAt: Long = 0, onFinished: () -> Unit = {}) {
        val currentPlan = plan
        if (foreground || currentPlan.dueAt == 0L) { onFinished(); return }
        val nowElapsed = SystemClock.elapsedRealtime()
        if (source == "alarm" && (alarmDueAt != currentPlan.dueAt || nowElapsed < currentPlan.dueAt)) {
            onFinished()
            return
        }
        // Record delivery before the in-flight read guard; elapsed time alone is not delivery.
        val updatedPlan = if (source == "alarm") currentPlan.onAlarm(alarmDueAt, nowElapsed) else currentPlan
        if (updatedPlan != currentPlan) plan = updatedPlan
        val triggerSource = when (source) {
            "manual" -> "手动检查"
            "alarm" -> "闹钟"
            Intent.ACTION_SCREEN_ON -> "屏幕亮起"
            Intent.ACTION_USER_PRESENT -> "用户解锁"
            else -> source
        }
        if (window != null || loading?.isActive == true) { onFinished(); return }
        loading = scope.launch {
            try {
                if (dueAt == 0L || foreground) {
                    return@launch
                }
                val eligibility = eligibility()
                if (!eligibility.allowed) { cancelPlan(requireNotNull(eligibility.cancellationReason)); return@launch }
                val now = SystemClock.elapsedRealtime()
                if (now < dueAt) {
                    if (arm(dueAt) == AlarmType.FAILED) reportStatus(FloatingReminderStage.RETRY_SCHEDULE_FAILED)
                    return@launch
                }
                val power = app.getSystemService(PowerManager::class.java)
                val keyguard = app.getSystemService(KeyguardManager::class.java)
                val triggerState = plan
                if (!triggerState.ready || !floatingReminderDue(dueAt, now, foreground, power.isInteractive,
                        keyguard.isKeyguardLocked, cooldown.until, System.currentTimeMillis())) {
                    // Cached processes may not receive SCREEN_ON/USER_PRESENT until Android
                    // unfreezes them. Non-wakeup alarms recover on wake without waking a sleeping
                    // device repeatedly; an interactive lock screen gets a short recheck.
                    if (triggerState.alarmReceived) {
                        waitForScreen(triggerSource, power.isInteractive, keyguard.isKeyguardLocked)
                    } else {
                        reportStatus(FloatingReminderStage.ALARM_PENDING)
                        logWait(triggerSource, "闹钟尚未回调")
                    }
                    return@launch
                }
                val requestedPlan = plan
                val history = loadFloatingReminderHistory {
                    AppDatabase.get(app).playbackDao().latestWatchedForReminder()
                }
                val afterReadEligibility = eligibility()
                when (floatingReminderAfterRead(requestedPlan, plan, foreground,
                    afterReadEligibility.allowed, power.isInteractive, keyguard.isKeyguardLocked)) {
                    FloatingReminderAfterRead.OBSOLETE -> return@launch
                    FloatingReminderAfterRead.CANCEL -> {
                        cancelPlan(requireNotNull(afterReadEligibility.cancellationReason))
                        return@launch
                    }
                    FloatingReminderAfterRead.WAIT_FOR_SCREEN -> {
                        // The delivery alarm has already been consumed. Persisted readiness alone
                        // cannot wake a killed/cached process; keep the non-wakeup recheck alive.
                        waitForScreen(triggerSource, power.isInteractive, keyguard.isKeyguardLocked)
                        return@launch
                    }
                    FloatingReminderAfterRead.SHOW -> Unit
                }
                val drama = when (history) {
                    is FloatingReminderHistoryResult.Loaded -> history.drama
                    FloatingReminderHistoryResult.TimedOut -> {
                        log("触发：来源=$triggerSource，读取观看记录超时，保留原计划，1分钟后重试")
                        retry(FloatingReminderStage.HISTORY_TIMEOUT)
                        return@launch
                    }
                }
                if (drama == null || drama.title.isBlank()) {
                    cancelPlan(FloatingScheduleReason.NO_WATCH_HISTORY)
                    return@launch
                }
                reportStatus(FloatingReminderStage.READY)
                val exposure = FloatingReminderExposure(
                    plan.reminderId.ifEmpty { UUID.randomUUID().toString() }, plan.scheduleId, analytics,
                )
                val next = FloatingReminderWindow(app, drama, onClose = {
                    exposure.click(FloatingClickTarget.CLOSE)
                    val nowWall = System.currentTimeMillis()
                    cooldown = cooldown.dismiss(nowWall)
                    completePlan()
                    hide()
                }, onContinue = { target ->
                    exposure.click(target)
                    // Launch only on explicit user tap; playback routing restores the episode position.
                    runCatching {
                        app.startActivity(LauncherShortcuts.createPlaybackIntent(app, drama.dramaId, drama.lastEpisodeIndex,
                            source = ReelPerksAnalytics.PlaySource.FLOATING_REMINDER)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.onSuccess { cooldown = FloatingReminderCooldown(); completePlan(); hide() }
                        .onFailure { CoreLogger.w("FloatingReminder: 打开播放页失败", it) }
                })
                if (next.show()) {
                    window = next
                    reportStatus(FloatingReminderStage.RENDER_PENDING)
                    next.whenVisible {
                        if (window === next) {
                            exposure.shown()
                            completePlan()
                            log("触发：来源=$triggerSource，屏幕亮起且已解锁，已展示，剧集ID=${drama.dramaId}，集数索引=${drama.lastEpisodeIndex}")
                        }
                    }
                } else {
                    log("触发：来源=$triggerSource，展示失败，1分钟后重试")
                    retry(FloatingReminderStage.WINDOW_ADD_FAILED)
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                CoreLogger.w("FloatingReminder: 展示悬浮窗失败", error)
                if (dueAt > 0 && !foreground) retry(FloatingReminderStage.DISPLAY_EXCEPTION)
            } finally { onFinished() }
        }
    }

    private fun waitForScreen(source: String, interactive: Boolean, locked: Boolean) {
        val stage = when {
            !interactive -> FloatingReminderStage.SCREEN_OFF
            locked -> FloatingReminderStage.SCREEN_LOCKED
            else -> FloatingReminderStage.COOLDOWN
        }
        val alarm = arm(SystemClock.elapsedRealtime() + if (interactive) 5_000L else 60_000L, wakeup = false)
        reportStatus(if (alarm == AlarmType.FAILED) FloatingReminderStage.RETRY_SCHEDULE_FAILED else stage)
        logWait(source, when {
            !interactive -> "屏幕未亮起"
            locked -> "设备未解锁"
            else -> "冷却未结束"
        })
    }

    private fun reportStatus(stage: FloatingReminderStage) {
        val current = plan
        val updated = analytics.status(current, stage)
        if (updated != current) plan = updated
    }

    private fun retry(stage: FloatingReminderStage) {
        val alarm = arm(SystemClock.elapsedRealtime() + 60_000L)
        reportStatus(if (alarm == AlarmType.FAILED) FloatingReminderStage.RETRY_SCHEDULE_FAILED else stage)
    }

    private fun logWait(source: String, reason: String) {
        if (lastWaitReason == reason) return
        log("触发：来源=$source，暂不展示，原因=$reason")
        lastWaitReason = reason
    }

    private fun hide() {
        window?.dismiss()
        window = null
    }

    private fun cancelAlarm(): Boolean = runCatching { alarms.cancel(operation()) }
        .onFailure { CoreLogger.w("FloatingReminder: 取消闹钟失败", it) }.isSuccess

    /** Consuming a shown reminder is completion, not cancellation of an unshown plan. */
    private fun completePlan() {
        cancelAlarm()
        plan = FloatingReminderTriggerState()
        lastWaitReason = null
    }

    // Avoid CoroutineScope.cancel(String) shadowing this cleanup inside launch/click callbacks.
    private fun cancelPlan(reason: FloatingScheduleReason) {
        val cancelled = plan
        val success = cancelAlarm()
        plan = FloatingReminderTriggerState()
        if (cancelled.dueAt > 0) {
            analytics.schedule(cancelled, "cancel", reason, success)
            if (reason != FloatingScheduleReason.PLAN_REPLACED) log("触发：计划已取消，原因=${reason.description}")
        }
        lastWaitReason = null
        hide()
    }

    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
    fun delayMillis(): Long = if (BuildConfig.SHOW_LOG) prefs.getLong("debug_delay_ms", FLOATING_DEFAULT_DELAY_MS) else FLOATING_DEFAULT_DELAY_MS
    fun setDebugDelay(value: Long) {
        if (!BuildConfig.SHOW_LOG || value !in listOf(20_000L, 60_000L, 300_000L, FLOATING_DEFAULT_DELAY_MS)) return
        prefs.edit().putLong("debug_delay_ms", value).apply()
    }
    fun resetDebugCooldown() { if (BuildConfig.SHOW_LOG) { cooldown = FloatingReminderCooldown() } }
    fun debugStatus() = "开关=${sessionEnabled ?: FloatingRemindersConfig.currentEnabled}，授权=${Settings.canDrawOverlays(app)}，正在画中画=$inPip，通知=${ResidentNotificationConfig.mode.value.wireValue}\n精准闹钟=${canScheduleExact()}，连续关闭=${cooldown.dismissals}，冷却剩余=${((cooldown.until - System.currentTimeMillis()).coerceAtLeast(0) / 60_000)} 分钟"
    private fun formatLogDuration(milliseconds: Long): String {
        val duration = milliseconds.coerceAtLeast(0)
        if (duration == 0L) return "0秒"
        if (duration < 1_000) return "不足1秒"
        val totalSeconds = duration / 1_000
        val days = totalSeconds / 86_400
        val hours = totalSeconds % 86_400 / 3_600
        val minutes = totalSeconds % 3_600 / 60
        val seconds = totalSeconds % 60
        return buildString {
            if (days > 0) append("${days}天")
            if (hours > 0) append("${hours}小时")
            if (minutes > 0) append("${minutes}分钟")
            if (seconds > 0) append("${seconds}秒")
        }
    }

    private fun log(message: String) = CoreLogger.d("FloatingReminder: $message")
}

private const val FLOATING_ALARM_PLAN_EXTRA = "floating_plan_due_at"

class FloatingReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        FloatingPermissionController.reminders(context).checkDue(
            source = "alarm", alarmDueAt = intent.getLongExtra(FLOATING_ALARM_PLAN_EXTRA, 0),
        ) { pending.finish() }
    }
}
