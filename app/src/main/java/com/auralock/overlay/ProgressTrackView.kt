package com.auralock.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import com.auralock.R

internal class ProgressTrackView(
    context: Context,
    private val seekEnabled: () -> Boolean,
    private val start: () -> Unit,
    private val preview: (Float) -> Unit,
    private val commit: (Float) -> Unit,
    private val cancel: () -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3DFFFFFF }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
    private val easing = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    private var fraction = 0f
    private var displayScale = 1f
    private var thickness = 4f * density
    private var tracking = false
    private var animation: ValueAnimator? = null

    init {
        contentDescription = context.getString(R.string.seek_track)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
    }

    fun update(progress: Float) {
        if (tracking || fraction == progress) return
        fraction = progress
        invalidate()
    }

    fun cancelTracking() {
        if (tracking) {
            tracking = false
            cancel()
        }
        animation?.cancel()
        thickness = 4f * density * displayScale
        invalidate()
    }

    fun resize(scale: Float) {
        displayScale = scale
        cancelTracking()
    }

    override fun onDraw(canvas: Canvas) {
        val radius = thickness * 0.5f
        val top = height * 0.5f - radius
        val bottom = top + thickness
        canvas.drawRoundRect(0f, top, width.toFloat(), bottom, radius, radius, trackPaint)
        if (fraction > 0f) {
            canvas.drawRoundRect(0f, top, width * fraction, bottom, radius, radius, fillPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!seekEnabled()) return false
                tracking = true
                start()
                animateThickness(expanded = true)
                scrub(event.x)
            }
            MotionEvent.ACTION_MOVE -> if (tracking) scrub(event.x)
            MotionEvent.ACTION_UP -> if (tracking) {
                if (seekEnabled()) {
                    scrub(event.x)
                    tracking = false
                    commit(fraction)
                    performClick()
                } else cancelTracking()
                animateThickness(expanded = false)
            }
            MotionEvent.ACTION_CANCEL -> if (tracking) {
                tracking = false
                cancel()
                animateThickness(expanded = false)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, 0f, 1f, fraction,
        )
        if (seekEnabled()) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val target = when (action) {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id ->
                arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, fraction)
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD.id -> fraction + 0.05f
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD.id -> fraction - 0.05f
            else -> null
        }
        if (target == null || !target.isFinite() || !seekEnabled()) return super.performAccessibilityAction(action, arguments)
        start()
        fraction = target.coerceIn(0f, 1f)
        preview(fraction)
        commit(fraction)
        invalidate()
        return true
    }

    private fun scrub(x: Float) {
        if (width <= 0) return
        fraction = (x / width).coerceIn(0f, 1f)
        preview(fraction)
        invalidate()
    }

    private fun animateThickness(expanded: Boolean) {
        animation?.cancel()
        animation = ValueAnimator.ofFloat(thickness, (if (expanded) 7f else 4f) * density * displayScale).apply {
            duration = if (expanded) 80 else 140
            interpolator = easing
            addUpdateListener {
                thickness = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }
}
