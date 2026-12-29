package com.kineticafeel.shortdrama.pushintegration

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import com.kineticafeel.push.PushCenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Dev flavor only: arms an RTC exact alarm when the app next enters the background. */
object RetentionAlarmDebugController {
    private const val PREFS = "dev_retention_exact_alarm"
    private const val KEY_PENDING_HOURS = "pending_hours"
    private const val ACTION_TRIGGER =
        "com.kineticafeel.shortdrama.action.DEV_RETENTION_EXACT_ALARM"
    private const val EXTRA_HOURS = "hours"
    private const val EXTRA_TRIGGER_AT = "trigger_at"
    private const val LOG_TAG = "CashDramaPush"

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
    }

    fun permissionIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = "package:${context.packageName}".toUri()
        }
    }

    /** The alarm starts counting from the next ProcessLifecycleOwner onStop callback. */
    fun arm(context: Context, hours: Int): Boolean {
        if (hours !in SUPPORTED_HOURS || !canScheduleExactAlarms(context)) return false
        prefs(context).edit { putInt(KEY_PENDING_HOURS, hours) }
        Log.d(LOG_TAG, "[召回测试闹钟待命] 阶段=${hours}h 说明=切到后台后开始计时")
        return true
    }

    fun onAppBackgrounded(context: Context, inactiveFromMillis: Long) {
        val preferences = prefs(context)
        val hours = preferences.getInt(KEY_PENDING_HOURS, 0)
        if (hours !in SUPPORTED_HOURS) return
        if (!canScheduleExactAlarms(context)) {
            Log.d(LOG_TAG, "[召回测试闹钟设置失败] 阶段=${hours}h 原因=没有精准闹钟权限")
            return
        }

        val triggerAtMillis = inactiveFromMillis + hours * HOUR_MILLIS
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            hours,
            Intent(context, DevRetentionAlarmReceiver::class.java).apply {
                action = ACTION_TRIGGER
                putExtra(EXTRA_HOURS, hours)
                putExtra(EXTRA_TRIGGER_AT, triggerAtMillis)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val scheduled = runCatching {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        }.isSuccess
        if (scheduled) {
            preferences.edit { remove(KEY_PENDING_HOURS) }
            Log.d(
                LOG_TAG,
                "[召回测试闹钟已设置] 阶段=${hours}h 触发时间=${formatTime(triggerAtMillis)} " +
                    "说明=可修改系统时间到触发点",
            )
        } else {
            Log.d(LOG_TAG, "[召回测试闹钟设置失败] 阶段=${hours}h 原因=AlarmManager调用失败")
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun formatTime(millis: Long): String =
        Instant.ofEpochMilli(millis)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))

    internal fun readHours(intent: Intent): Int = intent.getIntExtra(EXTRA_HOURS, 0)
    internal fun readTriggerAt(intent: Intent): Long = intent.getLongExtra(EXTRA_TRIGGER_AT, 0L)
    internal fun isTriggerIntent(intent: Intent): Boolean = intent.action == ACTION_TRIGGER

    private val SUPPORTED_HOURS = setOf(24, 48)
    private const val HOUR_MILLIS = 60L * 60L * 1_000L
}

class DevRetentionAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!RetentionAlarmDebugController.isTriggerIntent(intent)) return
        val hours = RetentionAlarmDebugController.readHours(intent)
        val triggerAt = RetentionAlarmDebugController.readTriggerAt(intent)
        if (hours !in setOf(24, 48) || triggerAt <= 0L) return

        Log.d(
            "CashDramaPush",
            "[召回测试闹钟回调] 阶段=${hours}h 当前时间=${System.currentTimeMillis()} " +
                "预定时间=$triggerAt 下一步=进入真实FCM调度",
        )
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                PushCenter.triggerFcmForTesting("dev-exact-alarm-${hours}h-$triggerAt")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
