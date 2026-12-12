package com.auralock.media

import android.media.session.MediaController
import androidx.annotation.MainThread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object MediaRepository {
    private val mutableState = MutableStateFlow<MediaTrackState>(MediaTrackState.Idle)
    val state: StateFlow<MediaTrackState> = mutableState.asStateFlow()
    private var controller: MediaController? = null

    @MainThread
    internal fun publish(state: MediaTrackState, controller: MediaController?) {
        this.controller = controller
        mutableState.value = state
    }

    @MainThread
    fun togglePlayPause() {
        val track = state.value as? MediaTrackState.Active ?: return
        val controls = controller?.transportControls ?: return
        if (track.isPlaying) controls.pause() else controls.play()
    }

    @MainThread
    fun skipToNext() { controller?.transportControls?.skipToNext() }

    @MainThread
    fun skipToPrevious() { controller?.transportControls?.skipToPrevious() }

    @MainThread
    fun seekTo(positionMs: Long) {
        val track = state.value as? MediaTrackState.Active ?: return
        if (track.durationMs > 0) {
            controller?.transportControls?.seekTo(positionMs.coerceIn(0, track.durationMs))
        }
    }
}
