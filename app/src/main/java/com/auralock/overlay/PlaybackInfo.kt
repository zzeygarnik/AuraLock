package com.auralock.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.auralock.R
import com.auralock.lockscreen.LockscreenGeometry
import com.auralock.media.MediaRepository
import com.auralock.media.MediaTrackState
import java.util.Locale
import kotlin.math.roundToInt

internal class PlaybackInfo(
    context: Context,
    private val canControl: () -> Boolean,
    private val onOutsideInteraction: () -> Unit,
) : LinearLayout(context) {
    private var track: MediaTrackState.Active? = null
    private var seekTrackKey: String? = null
    private var displayScale = 1f

    private val title = label(18f, Color.WHITE).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        ellipsize = TextUtils.TruncateAt.MARQUEE
        marqueeRepeatLimit = -1
    }
    private val artist = label(14f, 0xB8FFFFFF.toInt())
    private val elapsed = timeLabel(Gravity.START)
    private val remaining = timeLabel(Gravity.END)
    private val trackBar = ProgressTrackView(
        context,
        seekEnabled = { canControl() && (track?.durationMs ?: 0L) > 0L },
        start = { seekTrackKey = track?.trackKey },
        preview = { progress -> track?.let { showTimes(positionFor(progress, it.durationMs), it.durationMs) } },
        commit = ::finishSeek,
        cancel = {
            seekTrackKey = null
            updateProgress()
        },
    )
    private val progressRow = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(elapsed, LayoutParams(dp(50), LayoutParams.MATCH_PARENT))
        addView(trackBar, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(remaining, LayoutParams(dp(54), LayoutParams.MATCH_PARENT))
        visibility = View.GONE
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, dp(LockscreenGeometry.INFO_TITLE_HEIGHT_DP)))
        addView(artist, LayoutParams(LayoutParams.MATCH_PARENT, dp(LockscreenGeometry.INFO_ARTIST_HEIGHT_DP)))
        addView(progressRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(LockscreenGeometry.PROGRESS_HEIGHT_DP)))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_OUTSIDE) return super.dispatchTouchEvent(event)
        onOutsideInteraction()
        return false
    }

    fun bind(value: MediaTrackState.Active) {
        val previous = track
        track = value
        if (previous?.trackKey != value.trackKey || value.durationMs <= 0L) trackBar.cancelTracking()
        if (previous?.title != value.title) title.text = value.title.ifBlank { context.getString(R.string.unknown_title) }
        if (previous?.artist != value.artist) artist.text = value.artist.ifBlank { context.getString(R.string.unknown_artist) }
        progressRow.visibility = if (value.durationMs > 0L) View.VISIBLE else View.GONE
        updateProgress()
    }

    fun resize(geometry: LockscreenGeometry) {
        if (displayScale == geometry.infoScale) return
        displayScale = geometry.infoScale
        val density = resources.displayMetrics.density
        title.textSize = 18f * displayScale
        artist.textSize = 14f * displayScale
        elapsed.textSize = 11f * displayScale
        remaining.textSize = 11f * displayScale
        title.layoutParams = title.layoutParams.apply { height = geometry.infoSizePx(LockscreenGeometry.INFO_TITLE_HEIGHT_DP, density) }
        artist.layoutParams = artist.layoutParams.apply { height = geometry.infoSizePx(LockscreenGeometry.INFO_ARTIST_HEIGHT_DP, density) }
        progressRow.layoutParams = progressRow.layoutParams.apply { height = geometry.infoSizePx(LockscreenGeometry.PROGRESS_HEIGHT_DP, density) }
        elapsed.layoutParams = elapsed.layoutParams.apply { width = geometry.infoSizePx(50, density) }
        remaining.layoutParams = remaining.layoutParams.apply { width = geometry.infoSizePx(54, density) }
        trackBar.resize(displayScale)
    }

    fun setPlaybackVisible(visible: Boolean) {
        title.isSelected = visible
        if (!visible) trackBar.cancelTracking()
    }

    fun updateProgress() {
        val current = track ?: return
        if (current.durationMs <= 0L || seekTrackKey != null) return
        val elapsedMs = (SystemClock.elapsedRealtime() - current.positionUpdateTimeMs).coerceAtLeast(0L)
        val predicted = if (current.isPlaying && current.positionUpdateTimeMs > 0L && current.playbackSpeed.isFinite()) {
            current.positionMs + (elapsedMs * current.playbackSpeed.toDouble()).toLong()
        } else current.positionMs
        val position = predicted.coerceIn(0L, current.durationMs)
        showTimes(position, current.durationMs)
        trackBar.update((position.toDouble() / current.durationMs).toFloat())
    }

    private fun finishSeek(progress: Float) {
        val key = seekTrackKey
        seekTrackKey = null
        val current = track ?: return
        if (key == current.trackKey && current.durationMs > 0L && canControl()) {
            MediaRepository.seekTo(positionFor(progress, current.durationMs))
        } else updateProgress()
    }

    private fun showTimes(position: Long, duration: Long) {
        elapsed.text = formattedTime(position)
        remaining.text = "-${formattedTime((duration - position).coerceAtLeast(0L))}"
    }

    private fun positionFor(progress: Float, duration: Long) = (duration.toDouble() * progress).toLong()

    private fun formattedTime(ms: Long): String {
        val seconds = ms / 1_000L
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L)
    }

    private fun timeLabel(horizontalGravity: Int) = label(11f, 0xA6FFFFFF.toInt()).apply {
        gravity = horizontalGravity or Gravity.CENTER_VERTICAL
        fontFeatureSettings = "'tnum' 1"
    }

    private fun label(size: Float, color: Int) = TextView(context).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), 0xB0000000.toInt())
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}
