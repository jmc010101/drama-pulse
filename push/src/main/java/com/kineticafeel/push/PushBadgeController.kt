package com.kineticafeel.push

import android.app.NotificationManager
import android.content.Context
import androidx.core.content.edit
import kotlin.random.Random

private const val MIN_BADGE_NUMBER = 1
private const val MAX_TOTAL_BADGE_NUMBER = 99
private const val MAX_FCM_BADGE_SLOTS = 6
// Some launchers add the number from every active notification. Dividing the product cap across
// the six stable push slots guarantees a managed total of at most 96 instead of showing 99+.
private const val MAX_BADGE_NUMBER = MAX_TOTAL_BADGE_NUMBER / MAX_FCM_BADGE_SLOTS

/**
 * Owns the randomized app-icon number attached to FCM-triggered notifications.
 *
 * Android badges are backed by active notifications. The controller persists only the exact
 * FCM notifications carrying its randomized number, so clearing never removes unrelated local
 * push notifications or notifications posted by other parts of the host app.
 */
internal class PushBadgeController(
    context: Context,
    private val eligibilityProvider: PushBadgeEligibilityProvider,
    private val numberGenerator: () -> Int = { Random.nextInt(MIN_BADGE_NUMBER, MAX_BADGE_NUMBER + 1) },
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun numberForFcm(): Int? {
        val eligible = runCatching(eligibilityProvider::isEligible).getOrDefault(false)
        return resolveFcmBadgeNumber(eligible, numberGenerator)
    }

    fun onNotificationShown(notification: PushNotificationKey, badgeNumber: Int?) {
        val tracked = trackedNotifications().toMutableSet()
        val encoded = notification.encode()
        if (badgeNumber == null) {
            tracked.remove(encoded)
        } else {
            tracked.add(encoded)
        }
        // FCM handling may be the process's final callback before it is killed. Persist the
        // tracked notification synchronously so a later cold start can always clear it.
        preferences.edit(commit = true) {
            if (tracked.isEmpty()) {
                remove(KEY_TRACKED_NOTIFICATIONS)
            } else {
                putStringSet(KEY_TRACKED_NOTIFICATIONS, tracked)
            }
        }
    }

    fun clearOnAppForeground(): Boolean {
        val tracked = trackedNotifications()
        if (tracked.isEmpty()) return false
        val manager = appContext.getSystemService(NotificationManager::class.java)
        val cleared = manager != null && runCatching {
            tracked.mapNotNull(::decodeNotificationKey).forEach { manager.cancel(it.tag, it.id) }
        }.isSuccess
        if (cleared) {
            preferences.edit { remove(KEY_TRACKED_NOTIFICATIONS) }
        }
        return cleared
    }

    private fun trackedNotifications(): Set<String> =
        preferences.getStringSet(KEY_TRACKED_NOTIFICATIONS, emptySet()).orEmpty().toSet()

    private fun PushNotificationKey.encode(): String = "$tag$KEY_SEPARATOR$id"

    private fun decodeNotificationKey(value: String): PushNotificationKey? {
        val separatorIndex = value.lastIndexOf(KEY_SEPARATOR)
        if (separatorIndex <= 0 || separatorIndex == value.lastIndex) return null
        val tag = value.substring(0, separatorIndex)
        val id = value.substring(separatorIndex + 1).toIntOrNull() ?: return null
        return PushNotificationKey(tag, id)
    }

    private companion object {
        const val PREFERENCES_NAME = "cashdrama_push_badge"
        const val KEY_TRACKED_NOTIFICATIONS = "tracked_notifications"
        const val KEY_SEPARATOR = '|'
    }
}

internal fun resolveFcmBadgeNumber(
    eligible: Boolean,
    numberGenerator: () -> Int,
): Int? {
    if (!eligible) return null
    return numberGenerator().coerceIn(MIN_BADGE_NUMBER, MAX_BADGE_NUMBER)
}
