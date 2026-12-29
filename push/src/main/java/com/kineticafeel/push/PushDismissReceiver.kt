package com.kineticafeel.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class PushDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PushCenter.onNotificationDismissed(intent)
    }
}
