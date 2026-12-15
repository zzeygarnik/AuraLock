package com.auralock.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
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
import kotlin.math.ceil
import kotlin.math.roundToInt

internal class PlaybackInfo(
    context: Context,
    private val canControl: () -> Boolean,
    private val onOutsideInteraction: () -> Unit,
) : LinearLayout(context) {
    private var track: MediaTrackState.Active? = null
    private var seekTrackKey: String? = null
    private var pendingSeek: PendingSeek? = null
    private var displayScale = 1f
    private var timeWidthsDp = timeLabelWidthsDp(0L)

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
        start = {
            pendingSeek = null
            seekTrackKey = track?.trackKey
        },
        preview = { progress -> track?.let { showTimes(positionFor(progress, it.durationMs), it.durationMs) } },
        commit = ::finishSeek,
        cancel = {
            seekTrackKey = null
            updateProgress()
        },
    )
    private val progressRow = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(elapsed, LayoutParams(dp(timeWidthsDp.first), LayoutParams.MATCH_PARENT))
        addView(trackBar, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(remaining, LayoutParams(dp(timeWidthsDp.second), LayoutParams.MATCH_PARENT))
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
        if (previous?.trackKey != value.trackKey || value.durationMs <= 0L) {
            pendingSeek = null
            trackBar.cancelTracking()
        }
        val widths = timeLabelWidthsDp(value.durationMs)
        if (widths != timeWidthsDp) {
            timeWidthsDp = widths
            applyTimeWidths()
        }
        if (previous?.title != value.title) title.text = value.title.ifBlank { context.getString(R.string.unknown_title) }
        if (previous?.artist != value.artist) artist.text = value.artist.ifBlank { context.getString(R.string.unknown_artist) }
        progressRow.visibility = if (value.durationMs > 0L) View.VISIBLE else View.GONE
        updateProgress()
    }

    fun resize(geometry: LockscreenGeometry) {
        if (displayScale == geometry.infoScale) return
        displayScale = geometry.infoScale
        val density = resources.displayMetrics.density
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f * displayScale)
        artist.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f * displayScale)
        elapsed.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f * displayScale)
        remaining.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f * displayScale)
        title.layoutParams = title.layoutParams.apply { height = geometry.infoSizePx(LockscreenGeometry.INFO_TITLE_HEIGHT_DP, density) }
        artist.layoutParams = artist.layoutParams.apply { height = geometry.infoSizePx(LockscreenGeometry.INFO_ARTIST_HEIGHT_DP, density) }
        progressRow.layoutParams = progressRow.layoutParams.apply { height = geometry.infoSizePx(LockscreenGeometry.PROGRESS_HEIGHT_DP, density) }
        applyTimeWidths()
        trackBar.resize(displayScale)
    }

    fun setPlaybackVisible(visible: Boolean) {
        title.isSelected = visible
        if (!visible) {
            pendingSeek = null
            trackBar.cancelTracking()
        }
    }

    fun updateProgress() {
        val current = track ?: return
        if (current.durationMs <= 0L || seekTrackKey != null) return
        val now = SystemClock.elapsedRealtime()
        val activeSeek = pendingSeek?.takeIf {
            it.isActiveFor(current.trackKey, current.positionMs, current.positionUpdateTimeMs, now)
        }
        if (activeSeek == null) pendingSeek = null
        val position = activeSeek?.targetPositionMs ?: predictTrackPositionMs(
            positionMs = current.positionMs,
            positionUpdateTimeMs = current.positionUpdateTimeMs,
            playbackSpeed = current.playbackSpeed,
            isPlaying = current.isPlaying,
            durationMs = current.durationMs,
            nowElapsedRealtimeMs = now,
        )
        showTimes(position, current.durationMs)
        trackBar.update((position.toDouble() / current.durationMs).toFloat())
    }

    fun nextProgressDelayMs(): Long {
        val current = track ?: return 1_000L
        val now = SystemClock.elapsedRealtime()
        val activeSeek = pendingSeek?.takeIf {
            it.isActiveFor(current.trackKey, current.positionMs, current.positionUpdateTimeMs, now)
        }
        if (activeSeek != null) return (activeSeek.expiresAtMs - now).coerceIn(50L, 1_000L)
        val position = predictTrackPositionMs(
            positionMs = current.positionMs,
            positionUpdateTimeMs = current.positionUpdateTimeMs,
            playbackSpeed = current.playbackSpeed,
            isPlaying = current.isPlaying,
            durationMs = current.durationMs,
            nowElapsedRealtimeMs = now,
        )
        return nextSecondDelayMs(position, current.playbackSpeed, current.durationMs)
    }

    private fun finishSeek(progress: Float) {
        val key = seekTrackKey
        seekTrackKey = null
        val current = track ?: return
        if (key == current.trackKey && current.durationMs > 0L && canControl()) {
            val target = positionFor(progress, current.durationMs)
            pendingSeek = PendingSeek(
                trackKey = current.trackKey,
                targetPositionMs = target,
                basePositionMs = current.positionMs,
                baseUpdateTimeMs = current.positionUpdateTimeMs,
                expiresAtMs = SystemClock.elapsedRealtime() + SEEK_HOLD_MS,
            )
            showTimes(target, current.durationMs)
            trackBar.update(progress)
            MediaRepository.seekTo(target)
        } else updateProgress()
    }

    private fun applyTimeWidths() {
        val density = resources.displayMetrics.density
        elapsed.layoutParams = elapsed.layoutParams.apply {
            width = (timeWidthsDp.first * density * displayScale).roundToInt()
        }
        remaining.layoutParams = remaining.layoutParams.apply {
            width = (timeWidthsDp.second * density * displayScale).roundToInt()
        }
    }

    private fun showTimes(position: Long, duration: Long) {
        elapsed.text = formatTrackTime(position)
        remaining.text = "-${formatTrackTime((duration - position).coerceAtLeast(0L))}"
    }

    private fun positionFor(progress: Float, duration: Long) = (duration.toDouble() * progress).toLong()

    private fun timeLabel(horizontalGravity: Int) = label(11f, 0xA6FFFFFF.toInt()).apply {
        gravity = horizontalGravity or Gravity.CENTER_VERTICAL
        fontFeatureSettings = "'tnum' 1"
    }

    private fun label(sizeDp: Float, color: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp)
        setTextColor(color)
        gravity = Gravity.CENTER
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), 0xB0000000.toInt())
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val SEEK_HOLD_MS = 900L
    }
}

internal data class PendingSeek(
    val trackKey: String,
    val targetPositionMs: Long,
    val basePositionMs: Long,
    val baseUpdateTimeMs: Long,
    val expiresAtMs: Long,
) {
    fun isActiveFor(
        trackKey: String,
        positionMs: Long,
        positionUpdateTimeMs: Long,
        nowMs: Long,
    ): Boolean = this.trackKey == trackKey &&
        nowMs < expiresAtMs &&
        positionMs == basePositionMs &&
        positionUpdateTimeMs == baseUpdateTimeMs
}

internal fun formatTrackTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}

internal fun timeLabelWidthsDp(durationMs: Long): Pair<Int, Int> = when {
    durationMs >= 36_000_000L -> 66 to 72
    durationMs >= 3_600_000L -> 58 to 64
    else -> 50 to 54
}

internal fun predictTrackPositionMs(
    positionMs: Long,
    positionUpdateTimeMs: Long,
    playbackSpeed: Float,
    isPlaying: Boolean,
    durationMs: Long,
    nowElapsedRealtimeMs: Long,
): Long {
    if (durationMs <= 0L) return 0L
    val elapsedMs = (nowElapsedRealtimeMs - positionUpdateTimeMs).coerceAtLeast(0L)
    val predicted = if (isPlaying && positionUpdateTimeMs > 0L && playbackSpeed.isFinite()) {
        positionMs + (elapsedMs * playbackSpeed.toDouble()).toLong()
    } else {
        positionMs
    }
    return predicted.coerceIn(0L, durationMs)
}

internal fun nextSecondDelayMs(positionMs: Long, playbackSpeed: Float, durationMs: Long): Long {
    if (durationMs <= 0L || positionMs >= durationMs || !playbackSpeed.isFinite() || playbackSpeed <= 0f) {
        return 1_000L
    }
    val remainderInTrackMs = 1_000L - (positionMs.coerceAtLeast(0L) % 1_000L)
    val wallMs = ceil(remainderInTrackMs / playbackSpeed.toDouble()).toLong() + 16L
    return wallMs.coerceIn(50L, 1_500L)
}
