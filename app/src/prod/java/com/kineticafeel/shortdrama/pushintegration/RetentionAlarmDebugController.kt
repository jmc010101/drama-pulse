package com.kineticafeel.shortdrama.pushintegration

import android.content.Context
import android.content.Intent

/** Prod flavor no-op: exact-alarm test permission and receiver are absent from the manifest. */
object RetentionAlarmDebugController {
    fun canScheduleExactAlarms(context: Context): Boolean = false
    fun permissionIntent(context: Context): Intent? = null
    fun arm(context: Context, hours: Int): Boolean = false
    fun onAppBackgrounded(context: Context, inactiveFromMillis: Long) = Unit
}
