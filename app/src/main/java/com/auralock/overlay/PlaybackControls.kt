package com.auralock.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.animation.PathInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import com.auralock.R
import com.auralock.lockscreen.LockscreenGeometry
import com.auralock.media.MediaRepository
import kotlin.math.roundToInt

internal class PlaybackControls(context: Context, private val canControl: () -> Boolean) : LinearLayout(context) {
    private val easing = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    private val buttonSize = dp(LockscreenGeometry.CONTROLS_HEIGHT_DP)
    private val spacing = dp(LockscreenGeometry.CONTROLS_SPACING_DP)
    private var displayScale = 1f
    private val playIcon = TransportIcon(Glyph.PLAY, resources.displayMetrics.density)
    private val pauseIcon = TransportIcon(Glyph.PAUSE, resources.displayMetrics.density)
    private val previous = button(34, TransportIcon(Glyph.PREVIOUS, resources.displayMetrics.density), R.string.previous_track) {
        MediaRepository.skipToPrevious()
    }
    private val playPause = button(46, playIcon, R.string.play_track) { MediaRepository.togglePlayPause() }
    private val next = button(34, TransportIcon(Glyph.NEXT, resources.displayMetrics.density), R.string.next_track) {
        MediaRepository.skipToNext()
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        addView(previous, LayoutParams(buttonSize, buttonSize))
        addView(playPause, LayoutParams(buttonSize, buttonSize).apply { marginStart = spacing })
        addView(next, LayoutParams(buttonSize, buttonSize).apply { marginStart = spacing })
    }

    fun bind(isPlaying: Boolean) {
        val icon = if (isPlaying) pauseIcon else playIcon
        if (playPause.drawable === icon) return
        playPause.setImageDrawable(icon)
        playPause.contentDescription = context.getString(if (isPlaying) R.string.pause_track else R.string.play_track)
    }

    fun resize(geometry: LockscreenGeometry) {
        if (displayScale == geometry.controlsScale) return
        displayScale = geometry.controlsScale
        val density = resources.displayMetrics.density
        val size = geometry.controlsSizePx(LockscreenGeometry.CONTROLS_HEIGHT_DP, density)
        val gap = geometry.controlsSizePx(LockscreenGeometry.CONTROLS_SPACING_DP, density)
        resizeButton(previous, size, geometry.controlsSizePx(34, density), 0)
        resizeButton(playPause, size, geometry.controlsSizePx(46, density), gap)
        resizeButton(next, size, geometry.controlsSizePx(34, density), gap)
    }

    private fun resizeButton(button: ImageButton, size: Int, iconSize: Int, gap: Int) {
        button.layoutParams = LayoutParams(size, size).apply { marginStart = gap }
        val inset = (size - iconSize) / 2
        button.setPadding(inset, inset, inset, inset)
    }

    private fun button(iconSize: Int, icon: Drawable, label: Int, click: () -> Unit) = ImageButton(context).apply {
        background = null
        scaleType = ImageView.ScaleType.FIT_CENTER
        setImageDrawable(icon)
        val inset = (buttonSize - dp(iconSize)) / 2
        setPadding(inset, inset, inset, inset)
        contentDescription = context.getString(label)
        setOnClickListener { if (canControl()) click() }
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> if (canControl()) {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    view.animate().scaleX(0.84f).scaleY(0.84f).setDuration(80L).setInterpolator(easing).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140L).setInterpolator(easing).start()
            }
            false
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}

private enum class Glyph { PREVIOUS, PLAY, PAUSE, NEXT }

private class TransportIcon(glyph: Glyph, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(1.7f * density, 0f, density, 0xA0000000.toInt())
    }
    private val shape = Path().apply {
        when (glyph) {
            Glyph.PLAY -> triangle(4f, 21f, 3f, 21f)
            Glyph.PAUSE -> {
                addRoundRect(4.5f, 3.2f, 10f, 20.8f, 1.4f, 1.4f, Path.Direction.CW)
                addRoundRect(14f, 3.2f, 19.5f, 20.8f, 1.4f, 1.4f, Path.Direction.CW)
            }
            Glyph.PREVIOUS, Glyph.NEXT -> {
                triangle(3f, 17.8f, 4f, 20f)
                addRoundRect(18.5f, 4f, 21.7f, 20f, 1.25f, 1.25f, Path.Direction.CW)
                if (glyph == Glyph.PREVIOUS) transform(Matrix().apply { setScale(-1f, 1f, 12f, 12f) })
            }
        }
    }
    private val fittedShape = Path()
    private val transform = Matrix()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        transform.setScale(bounds.width() / 24f, bounds.height() / 24f)
        transform.postTranslate(bounds.left.toFloat(), bounds.top.toFloat())
        shape.transform(transform, fittedShape)
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(fittedShape, paint)

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private fun Path.triangle(left: Float, tip: Float, top: Float, bottom: Float) {
        val center = (top + bottom) * 0.5f
        moveTo(left, top + 1.3f)
        quadTo(left, top - 0.5f, left + 1.6f, top + 0.4f)
        lineTo(tip - 0.8f, center - 1.05f)
        quadTo(tip + 1f, center, tip - 0.8f, center + 1.05f)
        lineTo(left + 1.6f, bottom - 0.4f)
        quadTo(left, bottom + 0.5f, left, bottom - 1.3f)
        close()
    }
}
