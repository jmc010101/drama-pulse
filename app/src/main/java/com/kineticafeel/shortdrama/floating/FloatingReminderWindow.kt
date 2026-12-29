package com.kineticafeel.shortdrama.floating

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil.load
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.data.db.DramaStateEntity
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import kotlin.math.roundToInt
import net.corekit.core.log.CoreLogger

/** Small, non-modal system overlay: touches outside the card continue to the underlying app. */
internal class FloatingReminderWindow(
    baseContext: Context, drama: DramaStateEntity, onClose: () -> Unit, onContinue: (FloatingClickTarget) -> Unit,
) {
    private val context = baseContext.appLocalizedContext()
    private val wm = context.getSystemService(WindowManager::class.java)
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun text(value: String, size: Float, color: Int, weight: Int) = TextView(this.context).apply {
        text = value; textSize = size; setTextColor(color)
        typeface = if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight, false)
            else Typeface.create(if (weight >= 500) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        includeFontPadding = false
    }
    private val card = FloatingReminderDragCard(this.context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(0xFF221E21.toInt(), 16).apply { setStroke(dp(1), 0xFF513A37.toInt()) }
        foreground = RippleDrawable(ColorStateList.valueOf(0x14000000), null, rounded(Color.WHITE, 16))
        clipToOutline = true
        elevation = dp(6).toFloat()
        isFocusable = true
        setOnClickListener {
            onContinue(FloatingClickTarget.CARD)
        }
    }
    private var attached = false
    private var windowParams: WindowManager.LayoutParams? = null
    private var dragOriginX = 0
    private var dragOriginY = 0
    private val displayFrame = Rect()
    private val playIcon = ImageView(this.context).apply { setImageResource(R.drawable.floating_reminder_play) }
    private val button = FloatingReminderShimmerButton(this.context)
    private val buttonLabel = text(context.getString(R.string.withdraw_success_continue_watching), 16f, Color.WHITE, 500).apply {
        // Reserve vertical drawing room for the character hop without changing the button height.
        setPadding(0, dp(4), 0, dp(4))
    }
    // Some devices pause animation frames while the owning Activity is stopped.
    // A main-queue fallback must still make the overlay visible without user input.
    private val entranceFallback = Runnable {
        if (attached) {
            finishEntrance()
            updatePosition()
            button.startMotion(playIcon, buttonLabel)
        }
    }

    private fun finishEntrance() {
        card.removeCallbacks(entranceFallback)
        card.animate().setListener(null).withEndAction(null).cancel()
        card.alpha = 1f
        card.translationY = 0f
    }

    private fun clampPosition(params: WindowManager.LayoutParams) {
        card.getWindowVisibleDisplayFrame(displayFrame)
        val width = displayFrame.width().takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
        val height = displayFrame.height().takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels
        val margin = dp(8)
        params.x = params.x.coerceIn(margin, (width - card.width - margin).coerceAtLeast(margin))
        params.y = params.y.coerceIn(margin, (height - card.height - margin).coerceAtLeast(margin))
    }

    private fun updatePosition() {
        val params = windowParams ?: return
        if (!attached) return
        clampPosition(params)
        runCatching { wm.updateViewLayout(card, params) }
            .onFailure { CoreLogger.w("FloatingReminder: 更新悬浮窗位置失败", it) }
    }

    init {
        card.onDragStart = {
            finishEntrance()
            button.stopMotion()
            windowParams?.let { dragOriginX = it.x; dragOriginY = it.y }
        }
        card.onDragMove = { dx, dy ->
            windowParams?.let { it.x = dragOriginX + dx.roundToInt(); it.y = dragOriginY + dy.roundToInt() }
            updatePosition()
        }
        card.onDragEnd = {
            if (attached) button.startMotion(playIcon, buttonLabel)
        }
        card.onBoundsChanged = {
            windowParams?.width = minOf(dp(343), card.resources.displayMetrics.widthPixels - dp(32))
            updatePosition()
        }
        card.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) updatePosition()
        }
        val header = LinearLayout(this.context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(ImageView(this.context).apply {
            setImageDrawable(context.packageManager.getApplicationIcon(context.packageName))
            background = rounded(Color.TRANSPARENT, 4); clipToOutline = true
        }, LinearLayout.LayoutParams(dp(24), dp(24)))
        header.addView(text(context.getString(R.string.app_name), 14f, Color.WHITE, 500),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        val close = ImageView(this.context).apply {
            setImageResource(R.drawable.floating_reminder_close)
            setColorFilter(Color.WHITE)
            contentDescription = context.getString(R.string.cd_close)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = RippleDrawable(ColorStateList.valueOf(0x22000000), null, rounded(Color.WHITE, 12))
            setOnClickListener { onClose() }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(24), dp(24)))
        // Keep the 18dp artwork and original layout; reserve a 48dp touch target for closing.
        card.setCloseTarget(close, extraTouchPadding = dp(12))
        card.addView(header)
        val body = LinearLayout(this.context).apply { gravity = Gravity.TOP }
        body.addView(ImageView(this.context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(Color.rgb(26,26,26), 12); clipToOutline = true
            load(drama.cover)
            contentDescription = drama.title
        }, LinearLayout.LayoutParams(dp(110), dp(135)))
        val labels = LinearLayout(this.context).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(text(context.getString(R.string.floating_reminder_title), 18f, Color.WHITE, 600))
        labels.addView(text(drama.title, 16f, 0xFFE7DADB.toInt(), 500).apply {
            maxLines = 5; ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        body.addView(labels, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(18); marginEnd = dp(15) })
        card.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        button.apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            minimumHeight = dp(44)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = RippleDrawable(
                ColorStateList.valueOf(0x33000000),
                GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(0xFFFF8C27.toInt(), 0xFFFF592B.toInt(), 0xFFF5293B.toInt()),
                ).apply { cornerRadius = dp(28).toFloat() },
                rounded(Color.WHITE, 28),
            )
            contentDescription = context.getString(R.string.withdraw_success_continue_watching)
            isFocusable = true
            setOnClickListener { onContinue(FloatingClickTarget.BUTTON) }
        }
        button.addView(playIcon,
            LinearLayout.LayoutParams(dp(22), dp(22)))
        button.addView(buttonLabel,
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        card.addView(button, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); marginStart = dp(8); marginEnd = dp(8) })
    }

    fun show(): Boolean = runCatching {
        val width = minOf(dp(343), context.resources.displayMetrics.widthPixels - dp(32))
        val animate = ValueAnimator.areAnimatorsEnabled()
        card.alpha = if (animate) 0f else 1f
        card.translationY = if (animate) -dp(16).toFloat() else 0f
        val params = WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = (context.resources.displayMetrics.widthPixels - width) / 2
            y = dp(23)
            title = "Floating story reminder"
        }
        windowParams = params
        wm.addView(card, params)
        attached = true
        card.post {
            if (attached) {
                if (animate) card.animate().alpha(1f).translationY(0f).setDuration(280)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
                    .withEndAction {
                        card.removeCallbacks(entranceFallback)
                        if (attached) button.startMotion(playIcon, buttonLabel)
                    }.start()
                else button.startMotion(playIcon, buttonLabel)
                if (animate) card.postDelayed(entranceFallback, 400L)
            }
        }
        true
    }.getOrElse { CoreLogger.w("FloatingReminder: 添加悬浮窗失败", it); false }

    private var visibleAction: (() -> Unit)? = null
    private var visibilityQueued = false
    private val drawListener = ViewTreeObserver.OnDrawListener {
        // addView / animation scheduling does not imply visible pixels (notably in background).
        if (attached && card.isShown && card.alpha > 0f && visibleAction != null && !visibilityQueued) {
            visibilityQueued = true
            card.post {
                visibilityQueued = false
                if (attached && card.isShown && card.alpha > 0f) {
                    val action = visibleAction
                    visibleAction = null
                    removeDrawListener()
                    action?.invoke()
                }
            }
        }
    }

    private fun removeDrawListener() {
        if (card.viewTreeObserver.isAlive) card.viewTreeObserver.removeOnDrawListener(drawListener)
    }

    fun whenVisible(action: () -> Unit) {
        visibleAction = action
        card.viewTreeObserver.addOnDrawListener(drawListener)
        card.invalidate()
    }
    fun dismiss() {
        if (attached) {
            attached = false
            visibleAction = null
            removeDrawListener()
            finishEntrance()
            button.stopMotion()
            runCatching { wm.removeViewImmediate(card) }
            windowParams = null
        }
    }
}
