package com.kineticafeel.shortdrama.ui.pip

import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.appLocalizedContext

private const val PipLogTag = "ShortDramaPip"
private const val PipMoveTaskToBackDelayMillis = 320L

private val PipAspectRatio = Rational(2, 3)

val LocalPipEnabledState = staticCompositionLocalOf<MutableState<Boolean>> {
    mutableStateOf(false)
}

/** 从 Context 找到承载的 ComponentActivity。 */
fun Context.findActivity(): ComponentActivity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is ComponentActivity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** 当前是否处于画中画模式。 */
fun Context.isInPip(): Boolean {
    val activity = findActivity() ?: return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) activity.isInPictureInPictureMode else false
}

/** 当前设备与 Activity 是否支持画中画。 */
fun Context.canEnterPip(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
        findActivity() != null

fun Context.ensurePipAvailable(): Boolean {
    if (canEnterPip()) return true
    showAppLanguageToast(R.string.pip_unsupported)
    return false
}

fun Context.setPipAutoEnterEnabled(enabled: Boolean): Boolean {
    val activity = findActivity() ?: return false
    if (!canEnterPip()) return false
    val builder = PictureInPictureParams.Builder()
        .setAspectRatio(PipAspectRatio)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder
            .setAutoEnterEnabled(enabled)
            .setSeamlessResizeEnabled(true)
    }
    return runCatching {
        activity.setPictureInPictureParams(builder.build())
    }.onFailure { error ->
        Log.w(PipLogTag, "Failed to update picture-in-picture params", error)
    }.isSuccess
}

/**
 * switch 打开后把任务切到后台，由系统后台流程触发 PiP。
 * 延迟一小段时间是为了等底部弹框关闭，避免 PiP 窗口截到 sheet。
 */
fun Context.moveTaskToBackForPip(): Boolean {
    val activity = findActivity() ?: return false
    activity.window.decorView.postDelayed(
        {
            val moved = runCatching { activity.moveTaskToBack(true) }
                .onFailure { error -> Log.w(PipLogTag, "Failed to move task to back for picture-in-picture", error) }
                .getOrDefault(false)
            Log.d(PipLogTag, "moveTaskToBack returned $moved")
        },
        PipMoveTaskToBackDelayMillis,
    )
    return true
}

/**
 * More 面板里打开 switch 后的入口：先尝试直接进入 PiP，再用后台动作兜底。
 * 直接进入可以避开部分机型对 programmatic moveTaskToBack 不触发 auto-enter 的限制。
 */
fun Context.launchPipFromSwitch(isPlaying: Boolean): Boolean {
    if (!ensurePipAvailable()) return false
    setPipAutoEnterEnabled(isPlaying)
    if (isPlaying) {
        val entered = enterPip(showFailureToast = false)
        if (entered) return true
        return moveTaskToBackForPip()
    }
    return true
}

/** 进入画中画（竖屏短剧用较兼容的 2:3 窗口比例）。返回 false 表示设备/Activity 不支持或系统拒绝进入。 */
fun Context.enterPip(showFailureToast: Boolean = true): Boolean {
    val activity = findActivity() ?: return false
    if (activity.isInPip()) return true
    if (!canEnterPip()) {
        if (showFailureToast) showAppLanguageToast(R.string.pip_unsupported)
        return false
    }
    val builder = PictureInPictureParams.Builder()
        .setAspectRatio(PipAspectRatio)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder
            .setAutoEnterEnabled(true)
            .setSeamlessResizeEnabled(true)
    }
    val params = builder.build()
    val entered = runCatching {
        activity.setPictureInPictureParams(params)
        activity.enterPictureInPictureMode(params)
    }.onFailure { error ->
        Log.w(PipLogTag, "Failed to enter picture-in-picture", error)
    }.getOrDefault(false)
    Log.d(PipLogTag, "enterPictureInPictureMode returned $entered")
    if (!entered) {
        Log.w(PipLogTag, "System rejected picture-in-picture request")
        if (showFailureToast) showAppLanguageToast(R.string.pip_start_failed)
    }
    return entered
}

private fun Context.showAppLanguageToast(messageResId: Int) {
    Toast.makeText(this, appLocalizedContext().getString(messageResId), Toast.LENGTH_SHORT).show()
}

@Composable
fun rememberIsInPipMode(): Boolean {
    val context = LocalView.current.context
    var inPip by remember(context) { mutableStateOf(context.isInPip()) }
    DisposableEffect(context) {
        val activity = context.findActivity()
        val consumer = Consumer<PictureInPictureModeChangedInfo> { info ->
            inPip = info.isInPictureInPictureMode
        }
        activity?.addOnPictureInPictureModeChangedListener(consumer)
        onDispose { activity?.removeOnPictureInPictureModeChangedListener(consumer) }
    }
    return inPip
}
