package com.kineticafeel.push

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean

enum class PushPermissionAction {
    NONE,
    REQUEST_SYSTEM,
    OPEN_SETTINGS,
}

enum class PushPermissionStatus(val wire: String) {
    ALLOW("allow"),
    DENY("deny"),
    NOT_DETERMINED("not_determined"),
}

enum class PushChannelStatus(val wire: String) {
    ENABLED("enabled"),
    DISABLED("disabled"),
    NOT_SUPPORTED("not_supported"),
}

object PushPermission {
    private const val PREFS = "push_permission_state"
    private const val KEY_DENIAL_COUNT = "denial_count"
    private const val KEY_REQUEST_ATTEMPTED = "request_attempted"
    private const val TASK_SYSTEM_REQUEST_LIMIT = 2
    private val launchAttemptedInProcess = AtomicBoolean(false)

    const val runtimePermission: String = Manifest.permission.POST_NOTIFICATIONS

    fun requiresRuntimePermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun hasRuntimePermission(context: Context): Boolean = !requiresRuntimePermission() ||
        ContextCompat.checkSelfPermission(context, runtimePermission) == PackageManager.PERMISSION_GRANTED

    fun isGranted(context: Context): Boolean {
        if (requiresRuntimePermission() &&
            ContextCompat.checkSelfPermission(context, runtimePermission) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun status(context: Context): PushPermissionStatus = when {
        isGranted(context) -> PushPermissionStatus.ALLOW
        requiresRuntimePermission() && !hasRequestAttempted(context) ->
            PushPermissionStatus.NOT_DETERMINED
        else -> PushPermissionStatus.DENY
    }

    fun channelStatus(context: Context): PushChannelStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return PushChannelStatus.NOT_SUPPORTED
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return PushChannelStatus.ENABLED
        val activeChannelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            PushNotificationRenderer.CHANNEL_HEADS_UP
        } else {
            PushNotificationRenderer.CHANNEL_DEFAULT
        }
        val channel = manager.getNotificationChannel(activeChannelId)
            ?: return PushChannelStatus.ENABLED
        return if (channel.importance == NotificationManager.IMPORTANCE_NONE) {
            PushChannelStatus.DISABLED
        } else {
            PushChannelStatus.ENABLED
        }
    }

    /** Attempts the Android runtime prompt once per process, which corresponds to each cold launch. */
    fun shouldRequestOnLaunch(context: Context): Boolean {
        if (!requiresRuntimePermission() || isGranted(context)) return false
        val shouldRequest = launchAttemptedInProcess.compareAndSet(false, true)
        if (shouldRequest) markRequestAttempted(context)
        return shouldRequest
    }

    /** Records every denied runtime-permission result from either launch or the Tasks entry. */
    fun recordRequestResult(context: Context, granted: Boolean) {
        markRequestAttempted(context)
        if (granted) return
        val current = denialCount(context)
        prefs(context).edit().putInt(KEY_DENIAL_COUNT, current + 1).apply()
    }

    fun denialCount(context: Context): Int =
        prefs(context).getInt(KEY_DENIAL_COUNT, 0).coerceAtLeast(0)

    fun markRequestAttempted(context: Context) {
        prefs(context).edit().putBoolean(KEY_REQUEST_ATTEMPTED, true).apply()
    }

    private fun hasRequestAttempted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REQUEST_ATTEMPTED, false)

    /** Tasks requests the system dialog for the first two denials, then routes to notification settings. */
    fun taskAction(context: Context): PushPermissionAction = resolveTaskPermissionAction(
        granted = isGranted(context),
        runtimePermissionRequired = requiresRuntimePermission(),
        denialCount = denialCount(context),
        denialLimit = TASK_SYSTEM_REQUEST_LIMIT,
    )

    fun openSettings(context: Context) {
        val notificationSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(notificationSettings) }
            .onFailure {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
    }

    private fun prefs(context: Context) =
        context.appContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

internal fun resolveTaskPermissionAction(
    granted: Boolean,
    runtimePermissionRequired: Boolean,
    denialCount: Int,
    denialLimit: Int = 2,
): PushPermissionAction = when {
    granted -> PushPermissionAction.NONE
    runtimePermissionRequired && denialCount < denialLimit -> PushPermissionAction.REQUEST_SYSTEM
    else -> PushPermissionAction.OPEN_SETTINGS
}
