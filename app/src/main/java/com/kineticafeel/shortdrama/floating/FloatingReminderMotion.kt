package com.kineticafeel.shortdrama.floating

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.icu.text.BreakIterator
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Intercept only after touch slop: dragging over either action cancels its pending click. */
internal class FloatingReminderDragCard(context: Context) : LinearLayout(context) {
    var onDragStart: () -> Unit = {}
    var onDragMove: (Float, Float) -> Unit = { _, _ -> }
    var onDragEnd: () -> Unit = {}
    var onBoundsChanged: () -> Unit = {}
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var tracking = false
    private val closeBounds = Rect()
    private var closeTarget: View? = null
    private var closePadding = 0
    private var closeDelegate: TouchDelegate? = null
    private var closing = false

    fun setCloseTarget(target: View, extraTouchPadding: Int) {
        closeTarget = target
        closePadding = extraTouchPadding
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        closeTarget?.let {
            it.getDrawingRect(closeBounds)
            offsetDescendantRectToMyCoords(it, closeBounds)
            closeBounds.inset(-closePadding, -closePadding)
        }
    }

    init { isClickable = true }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            closing = closeTarget != null && closeBounds.contains(event.x.toInt(), event.y.toInt())
            closeDelegate = if (closing) TouchDelegate(Rect(closeBounds), closeTarget!!) else null
        }
        if (closing) {
            // Close owns its entire expanded hit area for this gesture; never start card dragging.
            // TouchDelegate retains native click/slop cancellation and pressed-state feedback.
            val delegated = MotionEvent.obtain(event)
            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) delegated.action = MotionEvent.ACTION_CANCEL
            closeDelegate?.onTouchEvent(delegated)
            delegated.recycle()
            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) closeDelegate = null
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                closing = false
                closeDelegate = null
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX; downY = event.rawY
                tracking = true; dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (tracking && event.pointerCount == 1) {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && dx * dx + dy * dy > slop * slop) {
                    dragging = true
                    // Cancel the original target (including button ripple / pressed state).
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    onDragStart()
                }
                if (dragging) { onDragMove(dx, dy); return true }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Avoid jumps when a different finger becomes pointer zero.
                tracking = false
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                if (dragging) onDragEnd()
                dragging = false
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
                if (dragging) { dragging = false; onDragEnd(); return true }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        post { onBoundsChanged() }
    }
}

/** One clock hands attention from the highlight to the play icon, then through the label. */
internal class FloatingReminderShimmerButton(context: Context) : LinearLayout(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderMatrix = Matrix()
    private var shader: LinearGradient? = null
    private var phase = 1f
    private var animator: ValueAnimator? = null
    private var playIcon: View? = null
    private var textWave: FloatingReminderTextWave? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shader = LinearGradient(0f, 0f, w * 0.28f, h * 0.6f,
            intArrayOf(Color.TRANSPARENT, 0x44FFFFFF, Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }

    fun startMotion(icon: View, label: TextView) {
        stopMotion()
        playIcon = icon
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) return
        textWave = FloatingReminderTextWave(label)
        animator = ValueAnimator.ofFloat(0f, FloatingReminderButtonTiming.CYCLE_MS).apply {
            duration = FloatingReminderButtonTiming.CYCLE_MS.toLong()
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator() // Only advances the draw clock, not spatial easing.
            addUpdateListener {
                val elapsed = it.animatedValue as Float
                phase = (elapsed / FloatingReminderButtonTiming.SWEEP_MS).coerceAtMost(1f)
                val lift = FloatingReminderButtonTiming.iconLift(elapsed)
                val scale = 1f + 0.12f * lift
                icon.scaleX = scale; icon.scaleY = scale
                icon.translationY = -1.5f * resources.displayMetrics.density * lift
                textWave?.update(elapsed)
                invalidate()
            }
            start()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val sweep = shader ?: return
        if (phase >= 1f) return
        // Smoothstep brings the narrow highlight in and out gently; no per-frame allocations.
        val eased = phase * phase * (3f - 2f * phase)
        shaderMatrix.setTranslate(-width * 0.4f + width * 1.8f * eased, 0f)
        sweep.setLocalMatrix(shaderMatrix)
        paint.shader = sweep
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), height / 2f, height / 2f, paint)
    }

    fun stopMotion() {
        animator?.cancel(); animator = null
        playIcon?.let { it.scaleX = 1f; it.scaleY = 1f; it.translationY = 0f }
        playIcon = null
        textWave?.reset(); textWave = null
        phase = 1f
        invalidate()
    }

    override fun onDetachedFromWindow() { stopMotion(); super.onDetachedFromWindow() }
}

/** Draw-only spans keep the native label's layout, shaping, wrapping and accessibility text.
 * ICU character boundaries keep accents, surrogate pairs and joined emoji together. */
private class FloatingReminderTextWave(private val label: TextView) {
    private class LiftSpan : CharacterStyle(), UpdateAppearance {
        var offset = 0
        override fun updateDrawState(paint: TextPaint) { paint.baselineShift += offset }
    }

    private val original = label.text
    private val spans = ArrayList<LiftSpan>()
    private val amplitude = 3f * label.resources.displayMetrics.density

    init {
        val text = original.toString()
        val styled = SpannableString(original)
        val boundaries = BreakIterator.getCharacterInstance(label.textLocale).apply { setText(text) }
        var start = boundaries.first()
        var end = boundaries.next()
        while (end != BreakIterator.DONE) {
            if (!text.substring(start, end).isBlank()) {
                val span = LiftSpan()
                spans.add(span)
                styled.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            start = end
            end = boundaries.next()
        }
        label.text = styled
    }

    fun update(elapsed: Float) {
        var changed = false
        spans.forEachIndexed { index, span ->
            val offset = (-amplitude * FloatingReminderButtonTiming.characterLift(elapsed, index, spans.size)).roundToInt()
            if (span.offset != offset) { span.offset = offset; changed = true }
        }
        if (changed) label.invalidate()
    }

    fun reset() { label.text = original }
}
