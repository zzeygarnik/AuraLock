package com.auralock.media

import android.graphics.Bitmap
import com.auralock.color.ExtractedPalette

sealed interface MediaTrackState {
    data object Idle : MediaTrackState

    data class Active(
        val packageName: String,
        val title: String,
        val artist: String,
        val artwork: Bitmap?,
        val colors: ExtractedPalette,
        val isPlaying: Boolean,
        val trackKey: String,
        val durationMs: Long,
        val positionMs: Long,
        val positionUpdateTimeMs: Long,
        val playbackSpeed: Float,
        val artworkDebugInfo: String = "",
    ) : MediaTrackState
}
