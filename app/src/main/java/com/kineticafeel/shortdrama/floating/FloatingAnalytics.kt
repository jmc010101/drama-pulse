package com.kineticafeel.shortdrama.floating

import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics

internal enum class FloatingScheduleReason(val wire: String, val description: String) {
    APP_BACKGROUND("app_background", "退到后台"),
    APP_FOREGROUND("app_foreground", "应用回到前台"),
    PERMISSION_REVOKED("permission_revoked", "悬浮窗权限已取消"),
    FEATURE_DISABLED("feature_disabled", "在线开关关闭"),
    PIP_ENABLED("pip_enabled", "正在使用画中画"),
    PLAYBACK_MODE("playback_mode", "常驻通知为播放模式"),
    PLAN_REPLACED("plan_replaced", "开始新的后台计时"),
    NO_WATCH_HISTORY("no_watch_history", "没有有效观看记录"),
}

internal enum class FloatingClickTarget(val wire: String) {
    BUTTON("button"), CARD("card"), CLOSE("close"),
}

internal enum class FloatingReminderStage(val status: String, val reason: String) {
    READY("ready", "conditions_met"),
    ALARM_PENDING("waiting", "alarm_pending"),
    SCREEN_OFF("waiting", "screen_off"),
    SCREEN_LOCKED("waiting", "screen_locked"),
    COOLDOWN("waiting", "cooldown"),
    RENDER_PENDING("waiting", "render_pending"),
    HISTORY_TIMEOUT("retrying", "history_timeout"),
    WINDOW_ADD_FAILED("retrying", "window_add_failed"),
    DISPLAY_EXCEPTION("retrying", "display_exception"),
    RETRY_SCHEDULE_FAILED("retrying", "retry_schedule_failed"),
}

internal class FloatingAnalytics(
    private val report: (String, Map<String, Any>) -> Unit = ReelPerksAnalytics::floatingTracking,
) {
    fun permissionShow(source: String) = report("floating_permission_guide_show", mapOf("source" to source))

    fun permissionResult(source: String, allowed: Boolean, permission: Boolean) = report(
        "floating_permission_guide_result",
        mapOf("source" to source, "result" to if (allowed) "allow" else "deny", "permission" to permission),
    )

    fun schedule(plan: FloatingReminderTriggerState, action: String, reason: FloatingScheduleReason, success: Boolean) {
        // Plans created before this schema have no matching set event; do not invent a cancel ID.
        if (plan.scheduleId.isEmpty()) return
        report("floating_reminder_schedule", mapOf(
            "schedule_id" to plan.scheduleId, "action" to action,
            "background_at" to plan.backgroundAt, "eligible_at" to plan.eligibleAt,
            "reason" to reason.wire, "result" to if (success) "success" else "fail",
        ))
    }

    /** Persist the returned state with the plan so process restarts do not repeat the same stage. */
    fun status(plan: FloatingReminderTriggerState, stage: FloatingReminderStage): FloatingReminderTriggerState {
        if (plan.dueAt <= 0 || plan.scheduleId.isEmpty() || plan.lastReportedStage == stage.name) return plan
        report("floating_reminder_status", mapOf(
            "schedule_id" to plan.scheduleId, "status" to stage.status, "reason" to stage.reason,
            "background_at" to plan.backgroundAt, "eligible_at" to plan.eligibleAt,
        ))
        return plan.copy(lastReportedStage = stage.name)
    }

    fun reminderShow(id: String, scheduleId: String) = report("floating_reminder_show", mapOf(
        "reminder_id" to id, "reminder_type" to "continue_watching",
    ) + scheduleFields(scheduleId))

    fun reminderClick(id: String, scheduleId: String, target: FloatingClickTarget) = report("floating_reminder_click", mapOf(
        "reminder_id" to id, "click_target" to target.wire,
    ) + scheduleFields(scheduleId))

    // Legacy plans have no paired schedule event; keep their exposure without inventing an ID.
    private fun scheduleFields(id: String): Map<String, Any> =
        if (id.isEmpty()) emptyMap() else mapOf("schedule_id" to id)

    companion object {
        const val FIRST_LAUNCH = "first_launch"
        const val TASK_TAB = "task_tab"
    }
}

/** Draw callbacks can repeat; a user click also proves this same reminder was visible. */
internal class FloatingReminderExposure(
    private val id: String,
    private val scheduleId: String,
    private val analytics: FloatingAnalytics,
) {
    private var shown = false
    fun shown() {
        if (shown) return
        shown = true
        analytics.reminderShow(id, scheduleId)
    }
    fun click(target: FloatingClickTarget) {
        shown()
        analytics.reminderClick(id, scheduleId, target)
    }
}
