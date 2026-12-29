package com.kineticafeel.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

internal class PushNotificationRenderer(
    private val context: Context,
    private val options: PushInstallOptions,
    private val assetResolver: PushAssetResolver,
) {
    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val defaultChannel = NotificationChannel(
            CHANNEL_DEFAULT,
            context.getString(R.string.push_channel_default_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.push_channel_default_description)
        }
        manager.createNotificationChannel(defaultChannel)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val headsUpChannel = NotificationChannel(
                CHANNEL_HEADS_UP,
                context.getString(R.string.push_channel_heads_up_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.push_channel_heads_up_description)
                enableVibration(true)
            }
            manager.createNotificationChannel(headsUpChannel)
        }
    }

    fun show(
        pushId: String,
        typeId: String,
        slot: String,
        destination: PushDestination,
        triggerSource: PushTriggerSource,
        variant: String,
        trackingValues: Map<String, String>,
        contentType: PushContentType,
        copy: PushCopy,
        badgeNumber: Int?,
        notificationTracking: NotificationTrackingValues,
    ): PushNotificationKey? {
        if (contentType.template != "reward_v1") return null
        return pushAttempt {
            showUnchecked(pushId, typeId, slot, destination, triggerSource, variant, trackingValues,
                contentType, copy, badgeNumber, notificationTracking)
        }.onFailure {
            PushDebugLogger(options.logTag).d("notification_error", "type" to typeId,
                "error" to "${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    private fun showUnchecked(
        pushId: String, typeId: String, slot: String, destination: PushDestination,
        triggerSource: PushTriggerSource, variant: String, trackingValues: Map<String, String>,
        contentType: PushContentType, copy: PushCopy, badgeNumber: Int?,
        notificationTracking: NotificationTrackingValues,
    ): PushNotificationKey? {
        val notificationTag = notificationTag(slot)
        val openIntent = openPendingIntent(
            pushId = pushId,
            typeId = typeId,
            destination = destination,
            notificationTag = notificationTag,
            triggerSource = triggerSource,
            variant = variant,
            trackingValues = trackingValues,
            notificationTracking = notificationTracking,
        )
        val iconRes = assetResolver.resolveDrawable(contentType.icon).takeIf { it != 0 }
            ?: builtInIcon(contentType.icon)
        val small = remoteViews(R.layout.push_notification_small, iconRes, copy)
        val big = remoteViews(R.layout.push_notification_big, iconRes, copy)
        val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            CHANNEL_HEADS_UP
        } else {
            CHANNEL_DEFAULT
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.push_ic_status)
            .setColor(ContextCompat.getColor(context, R.color.push_notification_accent))
            .setContentTitle(copy.title)
            .setContentText(copy.body)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(openIntent)
            .setDeleteIntent(dismissPendingIntent(pushId, typeId))
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setPriority(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    NotificationCompat.PRIORITY_HIGH
                } else {
                    NotificationCompat.PRIORITY_DEFAULT
                }
            )

        badgeNumber?.let(builder::setNumber)

        // Product policy: custom heads-up content is enabled only on Android 13+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            builder.setCustomHeadsUpContentView(
                remoteViews(R.layout.push_notification_heads_up, iconRes, copy)
            )
        }

        // Permission may be revoked between flow evaluation and the actual notify call.
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }

        NotificationManagerCompat.from(context).notify(notificationTag, NOTIFICATION_ID, builder.build())
        return PushNotificationKey(notificationTag, NOTIFICATION_ID)
    }

    private fun remoteViews(
        layoutId: Int,
        iconRes: Int,
        copy: PushCopy,
    ): RemoteViews = RemoteViews(context.packageName, layoutId).apply {
        // Body and CTA share the notification's contentIntent. Child click handlers would
        // bypass SystemUI's expand action when this view represents a collapsed group.
        when (layoutId) {
            R.layout.push_notification_small -> {
                setTextViewText(R.id.push_compact_body, copy.body)
                setTextViewText(R.id.push_compact_cta, copy.compactCta)
            }
            R.layout.push_notification_big -> {
                setImageViewResource(R.id.push_icon, iconRes)
                setTextViewText(R.id.push_title, copy.title)
                setTextViewText(R.id.push_body, copy.body)
                setTextViewText(R.id.push_cta, copy.cta)
            }
            R.layout.push_notification_heads_up -> {
                setImageViewResource(R.id.push_icon, iconRes)
                setTextViewText(R.id.push_body, copy.body)
                setTextViewText(R.id.push_cta, copy.cta)
            }
        }
    }

    private fun openPendingIntent(
        pushId: String,
        typeId: String,
        destination: PushDestination,
        notificationTag: String,
        triggerSource: PushTriggerSource,
        variant: String,
        trackingValues: Map<String, String>,
        notificationTracking: NotificationTrackingValues,
    ): PendingIntent {
        val intent = Intent().apply {
            setClassName(context, options.launchActivityClassName)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            NotificationTracking.attach(this, notificationTracking)
            putExtra(EXTRA_PUSH_ID, pushId)
            putExtra(EXTRA_PUSH_TYPE, typeId)
            putExtra(EXTRA_PUSH_DESTINATION, destination.wire)
            putExtra(EXTRA_PUSH_TRIGGER, triggerSource.name)
            putExtra(EXTRA_PUSH_VARIANT, variant)
            trackingValues[TRACKING_RECALL_STAGE]?.let { putExtra(EXTRA_RECALL_STAGE, it) }
            trackingValues[TRACKING_PUSH_LANGUAGE]?.let { putExtra(EXTRA_PUSH_LANGUAGE, it) }
            putExtra(EXTRA_NOTIFICATION_TAG, notificationTag)
            putExtra(EXTRA_NOTIFICATION_ID, NOTIFICATION_ID)
        }
        return PendingIntent.getActivity(
            context,
            pushId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun dismissPendingIntent(pushId: String, typeId: String): PendingIntent {
        val intent = Intent(context, PushDismissReceiver::class.java).apply {
            putExtra(EXTRA_PUSH_ID, pushId)
            putExtra(EXTRA_PUSH_TYPE, typeId)
        }
        return PendingIntent.getBroadcast(
            context,
            pushId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun builtInIcon(iconKey: String): Int = when (iconKey) {
        "check_in" -> R.drawable.push_icon_check_in
        "withdraw" -> R.drawable.push_icon_withdraw
        "treasure_chest" -> R.drawable.push_icon_treasure_chest
        "reminder" -> R.drawable.push_icon_reminder
        else -> R.drawable.push_icon_reminder
    }

    fun cancel(notificationTag: String, notificationId: Int) {
        pushAttempt { NotificationManagerCompat.from(context).cancel(notificationTag, notificationId) }
            .onFailure { PushDebugLogger(options.logTag).d("notification_cancel_error", "error" to it.message) }
    }

    private fun notificationTag(slot: String): String = "cashdrama:$slot"

    companion object {
        internal const val EXTRA_PUSH_ID = "com.kineticafeel.push.extra.PUSH_ID"
        internal const val EXTRA_PUSH_TYPE = "com.kineticafeel.push.extra.PUSH_TYPE"
        internal const val EXTRA_PUSH_DESTINATION = "com.kineticafeel.push.extra.PUSH_DESTINATION"
        internal const val EXTRA_PUSH_TRIGGER = "com.kineticafeel.push.extra.PUSH_TRIGGER"
        internal const val EXTRA_PUSH_VARIANT = "com.kineticafeel.push.extra.PUSH_VARIANT"
        internal const val EXTRA_RECALL_STAGE = "com.kineticafeel.push.extra.RECALL_STAGE"
        internal const val EXTRA_PUSH_LANGUAGE = "com.kineticafeel.push.extra.PUSH_LANGUAGE"
        internal const val EXTRA_NOTIFICATION_TAG = "com.kineticafeel.push.extra.NOTIFICATION_TAG"
        internal const val EXTRA_NOTIFICATION_ID = "com.kineticafeel.push.extra.NOTIFICATION_ID"

        internal const val CHANNEL_DEFAULT = "cashdrama_reward_reminders_v1"
        internal const val CHANNEL_HEADS_UP = "cashdrama_reward_alerts_v1"
        internal const val TRACKING_RECALL_STAGE = "recall_stage"
        internal const val TRACKING_PUSH_LANGUAGE = "push_language"
        private const val NOTIFICATION_ID = 1
    }
}

internal data class PushNotificationKey(
    val tag: String,
    val id: Int,
)
