package com.kineticafeel.shortdrama.floating

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.kineticafeel.shortdrama.R
import net.corekit.core.log.CoreLogger

/** Owns the install-once launch prompt and the independent one-shot Tasks entry. */
class FloatingPermissionController internal constructor(
    private val store: FloatingPermissionStore,
    private val readPermission: () -> Boolean,
    private val launchSettings: () -> Boolean,
    private val onFeatureChanged: (Boolean) -> Unit = {},
    private val analytics: FloatingAnalytics = FloatingAnalytics(),
) {
    var featureEnabled by mutableStateOf(true)
        private set
    var granted by mutableStateOf(readPermission())
        private set
    var promptVisible by mutableStateOf(false)
        private set
    var awaitingSettingsReturn by mutableStateOf(store.settingsPending)
        private set
    var launchResolved by mutableStateOf(store.promptFinished && !store.settingsPending)
        private set
    private var restoringSettingsReturn = store.settingsPending
    var taskCompleted by mutableStateOf(store.taskCompleted)
        private set
    var taskPending by mutableStateOf(store.taskPending)
        private set

    val showTask: Boolean get() = featureEnabled && !granted && !taskCompleted
    /** Tasks 发起的授权已确认，可以保存达标进度。 */
    val canCompleteTask: Boolean get() = featureEnabled && granted && taskPending && !taskCompleted && !awaitingSettingsReturn

    /** Applied before leaving the splash; disabling must not consume the install-once prompt. */
    fun applyFeatureEnabled(enabled: Boolean) {
        featureEnabled = enabled
        onFeatureChanged(enabled)
        if (!enabled) promptVisible = false
        launchResolved = !enabled || (store.promptFinished && !promptVisible && !awaitingSettingsReturn)
    }

    /** Readiness gates initial exposure only; revalidation must never unmount an open dialog. */
    fun onLaunchGatesChanged(ready: Boolean) {
        if (!featureEnabled || !ready || promptVisible || awaitingSettingsReturn) {
            return
        }
        granted = readPermission()
        if (store.promptFinished || granted) {
            store.promptHandled = true
            store.promptFinished = true
            if (store.trackingSource == FloatingAnalytics.FIRST_LAUNCH) {
                reportPermissionResult(allowed = granted)
            }
            launchResolved = true
            return
        }
        // Exposure is not completion. Restore an interrupted guide without another show event.
        store.promptFinished = false
        store.promptHandled = true
        promptVisible = true
        launchResolved = false
    }

    fun onPromptShown() {
        if (!promptVisible || store.trackingSource != null) return
        store.trackingSource = FloatingAnalytics.FIRST_LAUNCH
        analytics.permissionShow(FloatingAnalytics.FIRST_LAUNCH)
    }

    fun dismissPrompt() {
        if (!promptVisible) return
        onPromptShown()
        reportPermissionResult(allowed = false)
        store.promptFinished = true
        promptVisible = false
        launchResolved = true
    }

    /** Tasks calls this directly; only the cold-launch path displays the explanatory dialog. */
    fun openSettings(fromTask: Boolean = false) {
        if (!featureEnabled || awaitingSettingsReturn) {
            return
        }
        // A task must never overwrite the outstanding first-launch exposure.
        if (fromTask && ((store.promptHandled && !store.promptFinished) || store.trackingSource != null)) return
        if (!fromTask && !promptVisible) return
        if (fromTask && !taskCompleted) {
            store.taskPending = true
            taskPending = true
        }
        if (!fromTask) onPromptShown()
        promptVisible = false
        store.settingsLeft = false
        store.settingsPending = true
        awaitingSettingsReturn = true
        launchResolved = false
        val opened = launchSettings()
        if (opened && fromTask) {
            store.trackingSource = FloatingAnalytics.TASK_TAB
            analytics.permissionShow(FloatingAnalytics.TASK_TAB)
        }
        if (fromTask) {
            CoreLogger.d("Rewards: permission requested id=task:floating_permission:0 source=task_tab route=settings opened=$opened")
        }
        if (!opened) {
            if (fromTask) clearTaskRequest()
            finishSettingsReturn()
        }
    }

    fun onPause() {
        if (awaitingSettingsReturn) {
            store.settingsLeft = true
        }
    }

    fun onResume() {
        granted = readPermission()
        // An initial ON_RESUME or a recomposition is not a trip back from Settings.
        if (awaitingSettingsReturn && (store.settingsLeft || restoringSettingsReturn)) finishSettingsReturn()
    }

    private fun finishSettingsReturn() {
        granted = readPermission()
        store.settingsPending = false
        store.settingsLeft = false
        awaitingSettingsReturn = false
        restoringSettingsReturn = false
        if (store.trackingSource == FloatingAnalytics.TASK_TAB) {
            CoreLogger.d("Rewards: permission result id=task:floating_permission:0 source=task_tab route=settings granted=$granted")
            // 拒绝时结束本次请求。授权成功后由 Tasks 保存达标进度，待手动领取完成再结束请求。
            if (!granted) clearTaskRequest()
        }
        if (store.trackingSource == FloatingAnalytics.FIRST_LAUNCH) store.promptFinished = true
        reportPermissionResult(allowed = granted)
        launchResolved = !featureEnabled || store.promptFinished
    }

    private fun reportPermissionResult(allowed: Boolean) {
        val source = store.trackingSource ?: return
        store.trackingSource = null
        granted = readPermission()
        analytics.permissionResult(source, allowed, granted)
    }

    companion object {
        private var runtime: FloatingReminderRuntime? = null
        internal fun reminders(context: Context): FloatingReminderRuntime = runtime
            ?: FloatingReminderRuntime(context.applicationContext as Application).also { runtime = it }
        fun installReminders(application: Application) { reminders(application) }
        fun updatePip(context: Context, active: Boolean) { reminders(context).updatePip(active) }
    }

    fun markTaskCompleted() {
        store.taskCompleted = true
        taskCompleted = true
        clearTaskRequest()
    }

    private fun clearTaskRequest() {
        store.taskPending = false
        taskPending = false
    }
}

internal interface FloatingPermissionStore {
    var promptHandled: Boolean
    var promptFinished: Boolean
    var trackingSource: String?
    var settingsPending: Boolean
    var settingsLeft: Boolean
    /** 从 Tasks 发起的授权请求尚未领取，供从设置返回或重启时复核授权结果。 */
    var taskPending: Boolean
    /** 任务奖励已领取。 */
    var taskCompleted: Boolean
}

private class PreferencesFloatingPermissionStore(context: Context) : FloatingPermissionStore {
    private val prefs = context.getSharedPreferences("floating_permission", Context.MODE_PRIVATE)
    override var trackingSource: String?
        get() = prefs.getString("tracking_source", null)
        set(value) { prefs.edit().putString("tracking_source", value).apply() }
    override var promptHandled: Boolean
        get() = prefs.getBoolean("prompt_handled", false)
        set(value) { prefs.edit().putBoolean("prompt_handled", value).apply() }
    override var promptFinished: Boolean
        get() = restoredFloatingPromptFinished(
            storedFinished = if (prefs.contains("prompt_finished")) prefs.getBoolean("prompt_finished", false) else null,
            legacyHandled = promptHandled,
            trackingSource = trackingSource,
        )
        set(value) { prefs.edit().putBoolean("prompt_finished", value).apply() }
    override var settingsPending: Boolean
        get() = prefs.getBoolean("settings_pending", false)
        set(value) { prefs.edit().putBoolean("settings_pending", value).apply() }
    override var settingsLeft: Boolean
        get() = prefs.getBoolean("settings_left", false)
        set(value) { prefs.edit().putBoolean("settings_left", value).apply() }
    override var taskPending: Boolean
        get() = prefs.getBoolean("task_pending", false)
        set(value) { prefs.edit().putBoolean("task_pending", value).apply() }
    override var taskCompleted: Boolean
        get() = prefs.getBoolean("task_completed", false)
        set(value) { prefs.edit().putBoolean("task_completed", value).apply() }
}

/** Old installs used prompt_handled for exposure; a retained first-launch source is unfinished. */
internal fun restoredFloatingPromptFinished(storedFinished: Boolean?, legacyHandled: Boolean, trackingSource: String?): Boolean =
    storedFinished ?: (legacyHandled && trackingSource != FloatingAnalytics.FIRST_LAUNCH)

val LocalFloatingPermissionController = staticCompositionLocalOf<FloatingPermissionController?> { null }

@Composable
fun rememberFloatingPermissionController(): FloatingPermissionController {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val controller = remember(appContext) {
        FloatingPermissionController(
            store = PreferencesFloatingPermissionStore(appContext),
            onFeatureChanged = { FloatingPermissionController.reminders(appContext).configure(it) },
            readPermission = { Settings.canDrawOverlays(appContext) },
            launchSettings = {
                val opened = listOf(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${appContext.packageName}")),
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
                ).any { intent ->
                    runCatching {
                        appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.isSuccess
                }
                if (!opened) Toast.makeText(context, R.string.floating_settings_unavailable, Toast.LENGTH_SHORT).show()
                opened
            },
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller.onPause()
                Lifecycle.Event.ON_RESUME -> controller.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return controller
}
