package com.kineticafeel.push

import android.util.Log

/** Host-controlled logging switch. Configure it before [PushCenter.install]. */
object PushLogger {
    @Volatile
    internal var enabled: Boolean = false
        private set

    @Volatile
    internal var verboseEnabled: Boolean = false
        private set

    fun setLogEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    /** Opt in to quota/frequency fields and lifecycle/flow details. */
    fun setVerboseLogEnabled(enabled: Boolean) {
        verboseEnabled = enabled
    }
}

internal data class PushLogLine(val priority: Int, val message: String)

/** Structured Logcat output used only when the host app explicitly enables it. */
internal class PushDebugLogger(
    private val tag: String,
) {
    fun d(event: String, vararg fields: Pair<String, Any?>) {
        if (!PushLogger.enabled) return
        val verbose = PushLogger.verboseEnabled || Log.isLoggable(tag, Log.VERBOSE)
        val line = format(event, fields.toList(), verbose) ?: return
        Log.println(line.priority, tag, line.message)
    }

    internal fun format(event: String, fields: List<Pair<String, Any?>>, verbose: Boolean): PushLogLine? {
        val values = fields.toMap()
        val noDelivery = event == "trigger_complete" && values["displayed_types"] == "none"
        val failure = event.endsWith("_error") || (event == "type_skip" &&
            values["reason"] in setOf("candidate_error", "display_failed", "content_missing", "policy_missing"))
        val detail = event in detailEvents && !noDelivery && !failure
        val conciseSkip = event == "type_skip" || event == "flow_skip"
        if (detail && !verbose && !conciseSkip) return null
        val selected = if (!verbose) when (event) {
            "type_skip" -> listOf("type", "reason", "error")
            "flow_skip" -> listOf("types", "reason")
            "type_eligible" -> listOf("source", "type", "variant")
            "display" -> listOf("source", "type", "variant", "body", "locale", "destination", "push_id")
            "trigger_complete" -> listOf("source", "reason")
            else -> null
        } else null
        val outputFields = (selected?.mapNotNull { key ->
            fields.lastOrNull { it.first == key }
        } ?: fields).toMutableList().apply {
            val result = when (event) {
                "type_skip" -> if (verbose) "skipped" else null
                "type_eligible" -> if (verbose) "eligible" else null
                else -> null
            }
            if (result != null) {
                val typeIndex = indexOfLast { it.first == "type" }
                add((typeIndex + 1).coerceAtLeast(0), "result" to result)
            }
        }
        val suffix = outputFields.joinToString(separator = " ") { (key, value) ->
            "${fieldNames[key] ?: key}=${value.toLogValue(key)}"
        }
        val title = when {
            noDelivery -> "本次未发送"
            !verbose && event == "type_skip" -> "推送未命中"
            !verbose && event == "flow_skip" -> "推送跳过"
            else -> eventNames[event] ?: event
        }
        val priority = when {
            failure -> Log.WARN
            event == "type_eligible" || event == "display" -> Log.INFO
            detail && verbose -> Log.VERBOSE
            else -> Log.DEBUG
        }
        return PushLogLine(priority, if (suffix.isEmpty()) "[$title]" else "[$title] $suffix")
    }

    private fun Any?.toLogValue(key: String): String = when {
        this == null -> "无"
        this is Boolean -> if (this) "是" else "否"
        this is PushTriggerSource -> triggerSourceNames[this] ?: name
        this is String && key == "name" -> sceneNames[this] ?: this
        this is String && key == "flow" -> flowNames[this] ?: this
        this is String && key in setOf("type", "slot", "quota_key") -> typeNames[this] ?: this
        this is String && key == "reason" -> reasonNames[this] ?: this
        this is String && key == "result" -> resultNames[this] ?: this
        this is String && key == "fcm_entry" -> fcmEntryNames[this] ?: this
        this is String && key == "token_source" -> tokenSourceNames[this] ?: this
        this is String && key == "variant" -> variantNames[this] ?: this
        this is String && key in setOf("displayed_types", "types") -> when (this) {
            "none" -> "无"
            else -> split(',').joinToString(",") { typeNames[it] ?: it }
        }
        this is String -> replace('\n', ' ').replace('\r', ' ')
        else -> toString()
    }

    private companion object {
        val detailEvents = setOf(
            "scene", "trigger_received", "policy", "type_skip", "flow_skip", "flow_complete",
            "trigger_complete", "badge_set", "badge_cleared",
        )
        val eventNames = mapOf(
            "dispatch_error" to "推送触发异常",
            "runtime_error" to "推送运行异常",
            "install_error" to "推送初始化异常",
            "notification_error" to "通知构建或展示异常",
            "notification_cancel_error" to "通知移除异常",
            "config_cache_error" to "推送缓存异常",
            "resident_error" to "常驻通知异常",
            "timer_configured" to "推送定时器配置",
            "timer_stopped" to "前台服务定时器停止",
            "timer_tick_error" to "前台服务定时检查异常",
            "work_configured" to "WorkManager周期配置",
            "work_config_error" to "WorkManager周期配置异常",
            "timer_config_error" to "推送定时器配置异常",
            "install" to "推送模块初始化",
            "scene" to "应用场景变化",
            "trigger_received" to "收到推送触发",
            "fcm_received" to "收到FCM消息",
            "fcm_token_load_start" to "开始获取FCM Token",
            "fcm_token_loaded" to "获取FCM Token成功",
            "fcm_token_load_failed" to "获取FCM Token失败",
            "fcm_token_refreshed" to "监听到FCM Token刷新",
            "fcm_token_copy" to "FCM Token可复制",
            "fcm_token_upload_skip" to "跳过FCM Token上传",
            "fcm_token_upload_start" to "开始上传FCM Token",
            "fcm_token_upload_result" to "FCM Token上传结果",
            "badge_set" to "设置桌面角标",
            "badge_cleared" to "清除桌面角标",
            "policy" to "当前频控策略",
            "trigger_skip" to "本次未发送",
            "flow_skip" to "跳过推送链路",
            "type_skip" to "类型校验",
            "type_eligible" to "推送命中",
            "display" to "推送已发送",
            "flow_complete" to "推送链路完成",
            "trigger_complete" to "本次触发完成",
            "delivery_records_cleared" to "清理推送发送记录",
            "fallback_config_error" to "兜底推送配置异常",
            "delivery_callback_error" to "推送发送进度保存异常",
            "marketing_config_updated" to "提现营销配置已更新",
            "marketing_config_loaded" to "提现营销配置加载结果",
            "marketing_config_error" to "提现营销配置异常",
        )

        val fieldNames = mapOf(
            "operation" to "操作",
            "interval_minutes" to "周期分钟",
            "sdk" to "系统SDK",
            "name" to "场景",
            "source" to "触发场景",
            "event_id" to "事件ID",
            "foreground" to "是否前台",
            "message_id" to "消息ID",
            "fcm_entry" to "FCM入口",
            "token_source" to "Token来源",
            "token_fingerprint" to "Token指纹",
            "token_length" to "Token长度",
            "token" to "Token",
            "upload_configured" to "是否配置上传",
            "package" to "包名",
            "http_code" to "HTTP状态",
            "priority" to "实际优先级",
            "original_priority" to "原始优先级",
            "badge_number" to "角标数字",
            "min_interval_seconds" to "生效间隔秒",
            "configured_interval_seconds" to "配置间隔秒",
            "debug_override" to "本地覆盖",
            "flow" to "链路",
            "reason" to "原因",
            "result" to "结果",
            "remaining_seconds" to "剩余秒",
            "interval_seconds" to "间隔秒",
            "type" to "类型",
            "types" to "类型",
            "error" to "错误",
            "daily_count" to "今日已发",
            "daily_limit" to "每日上限",
            "quota_key" to "频控键",
            "variant" to "内容分支",
            "push_id" to "推送ID",
            "slot" to "通知槽",
            "displayed_count" to "展示数量",
            "displayed_types" to "展示类型",
            "success" to "是否成功",
            "content_updated" to "文案是否更新",
            "policy_updated" to "策略是否更新",
            "enabled" to "是否启用",
            "content_source" to "文案来源",
            "policy_source" to "策略来源",
            "variant_count" to "文案数量",
            "config_part" to "配置部分",
            "config_source" to "配置来源",
            "body" to "正文",
            "locale" to "语言",
            "destination" to "目标页面",
        )

        val triggerSourceNames = mapOf(
            PushTriggerSource.APP_BACKGROUND to "App压后台",
            PushTriggerSource.DEVICE_UNLOCK to "设备解锁",
            PushTriggerSource.PERIODIC_WORK to "WorkManager周期检查",
            PushTriggerSource.SERVICE_TIMER to "前台服务定时检查",
            PushTriggerSource.FCM to "FCM",
        )

        val sceneNames = mapOf(
            "app_foreground" to "App进入前台",
            "app_background" to "App进入后台",
            "device_unlock" to "设备解锁",
        )

        val flowNames = mapOf(
            "main" to "主链路",
            "main_fallback" to "主链路兜底",
            "retention" to "流失召回链路",
        )

        val typeNames = mapOf(
            "check_in" to "签到提醒",
            "withdraw_sprint" to "提现冲刺提醒",
            "treasure_chest" to "宝箱未领取提醒",
            "new_episodes" to "新剧集更新提醒",
            "cash_out_marketing" to "提现营销提醒",
            "retention" to "流失召回提醒",
        )

        val reasonNames = mapOf(
            "runtime_unavailable" to "推送初始化未完成",
            "timer_disabled" to "前台服务定时检查已关闭",
            "concurrent_duplicate" to "同类型短时间重复触发（5秒防重）",
            "foreground" to "App在前台",
            "permission" to "没有通知权限",
            "disabled" to "配置已关闭",
            "quiet_hours" to "处于静默时段",
            "duplicate" to "重复FCM事件",
            "trigger_not_allowed" to "当前触发场景不允许",
            "cooldown" to "仍在冷却时间内",
            "no_eligible_push" to "没有满足发送条件的推送",
            "channel_disabled" to "通知渠道已关闭",
            "policy_missing" to "缺少类型策略",
            "daily_disabled" to "每日上限为0",
            "prior_flow_already_sent" to "已有旧推送发送成功，本次不再发送营销推送",
            "cash_out_marketing_paid_only" to "提现营销仅对买量用户生效",
            "cash_out_marketing_regular_tiers_missing" to "普通提现档位不足两档",
            "marketing_data_unavailable" to "未提供营销推送业务数据",
            "candidate_error" to "业务条件校验异常",
            "ineligible" to "业务条件不满足",
            "money_feature_disabled" to "现金奖励功能未开启",
            "unsupported_business_type" to "不支持的业务推送类型",
            "check_in_already_completed" to "今日已经签到",
            "withdraw_brazil_only" to "提现冲刺仅对巴西葡语用户生效",
            "withdraw_market_unsupported" to "当前地区不支持提现冲刺",
            "withdraw_tier_config_empty" to "提现档位配置为空",
            "withdraw_reveal_check_in_not_met" to "签到天数未达到提现档位展示门槛",
            "withdraw_lottery_not_completed" to "尚未完成提现档位要求的抽奖",
            "withdraw_all_tiers_hidden" to "当前可用提现档位已被隐藏",
            "withdraw_unlock_check_in_not_met" to "签到天数未达到提现档位解锁门槛",
            "withdraw_no_watch_tier" to "没有需要看剧解锁的提现档位",
            "withdraw_all_watch_tiers_withdrawn" to "当前可用的看剧档位均已提现",
            "withdraw_watch_requirement_waived" to "抽奖已免除目标档位看剧要求",
            "withdraw_next_watch_tier_not_activated" to "下一看剧档位尚未通过抽奖激活",
            "withdraw_available_watch_requirements_completed" to "当前可用档位的观看要求均已完成",
            "treasure_no_remaining_draws" to "宝箱今日剩余次数不足",
            "treasure_countdown_not_ready" to "宝箱倒计时尚未结束",
            "retention_requires_fcm" to "流失召回仅允许FCM触发",
            "retention_inactive_time_missing" to "没有App进入后台的时间记录",
            "retention_clock_not_advanced" to "当前时间未晚于App进入后台时间",
            "retention_threshold_not_reached" to "尚未达到24小时召回门槛",
            "daily_limit" to "已达到每日上限",
            "stage_already_sent" to "当前召回阶段已经发送",
            "content_missing" to "缺少内容配置",
            "foreground_changed" to "校验期间App进入前台",
            "foreground_changed_after_display" to "通知发布后App进入前台",
            "foreground_changed_after_tracking" to "角标记录后App进入前台",
            "display_failed" to "系统通知展示失败",
            "fcm_upload_not_configured" to "未配置Token上传",
            "blank_token" to "Token为空",
            "already_uploaded" to "该Token已上传成功",
            "upload_in_progress" to "该Token正在上传",
        )

        val resultNames = mapOf(
            "skipped" to "跳过",
            "eligible" to "命中",
        )

        val fcmEntryNames = mapOf(
            "remote" to "真实FCM",
            "dev_exact_alarm" to "Dev精准闹钟",
        )

        val tokenSourceNames = mapOf(
            "initial" to "初始化获取",
            "refresh" to "刷新回调",
        )

        val variantNames = mapOf(
            "default" to "默认",
            "br_high_balance" to "特殊提现签到",
            "inactive_24h" to "24小时未打开",
            "inactive_48h" to "48小时未打开",
        )
    }
}
