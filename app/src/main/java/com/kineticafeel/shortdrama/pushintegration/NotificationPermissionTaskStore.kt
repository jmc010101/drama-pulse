package com.kineticafeel.shortdrama.pushintegration

import android.content.Context

/** 保存从 Tasks 发起的通知授权请求和领奖状态，支持从系统设置返回后恢复。 */
class NotificationPermissionTaskStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isPending(): Boolean = prefs.getBoolean(KEY_PENDING, false)

    fun isCompleted(): Boolean = prefs.getBoolean(KEY_COMPLETED, false)

    fun markStarted() {
        if (isCompleted()) return
        prefs.edit().putBoolean(KEY_PENDING, true).apply()
    }

    /** 拒绝后收起本次请求，避免后来从其他入口打开权限时误记任务进度。 */
    fun clearPending() {
        prefs.edit().putBoolean(KEY_PENDING, false).apply()
    }

    /** 手动领奖入账后记录完成状态。 */
    fun markCompleted() {
        prefs.edit()
            .putBoolean(KEY_PENDING, false)
            .putBoolean(KEY_COMPLETED, true)
            .apply()
    }

    private companion object {
        const val PREFS = "notification_permission_task"
        const val KEY_PENDING = "pending"
        const val KEY_COMPLETED = "completed"
    }
}
