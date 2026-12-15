package com.auralock.lockscreen

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object LockscreenSignalBus {
    data class WallpaperSignals(val keyguardLeaving: Boolean = false, val zoomed: Boolean = false)

    private val lockEngines = linkedMapOf<Any, Boolean>()

    private val mutableSignals = MutableStateFlow(WallpaperSignals())
    val wallpaperSignals = mutableSignals.asStateFlow()

    private val mutableLockWallpaperVisible = MutableStateFlow<Boolean?>(null)
    val lockWallpaperVisible = mutableLockWallpaperVisible.asStateFlow()

    private val mutableLockWallpaperShown = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val lockWallpaperShown = mutableLockWallpaperShown.asSharedFlow()

    private val mutableLastSystemUiEvent = MutableStateFlow<String?>(null)
    val lastSystemUiEvent = mutableLastSystemUiEvent.asStateFlow()

    fun keyguardGoingAway() = mutableSignals.update { it.copy(keyguardLeaving = true) }
    fun updateZoom(zoomed: Boolean) = mutableSignals.update { it.copy(zoomed = zoomed) }
    fun resetForLockscreen() { mutableSignals.value = WallpaperSignals() }

    fun updateLockWallpaper(engine: Any, isLockEngine: Boolean, visible: Boolean) {
        synchronized(lockEngines) {
            if (isLockEngine) {
                lockEngines[engine] = visible
            } else {
                lockEngines.remove(engine)
            }
            mutableLockWallpaperVisible.value =
                if (lockEngines.isEmpty()) null else lockEngines.values.any { it }
        }
        if (isLockEngine && visible) mutableLockWallpaperShown.tryEmit(Unit)
    }

    fun unregisterLockWallpaper(engine: Any) {
        synchronized(lockEngines) {
            if (lockEngines.remove(engine) != null) {
                mutableLockWallpaperVisible.value =
                    if (lockEngines.isEmpty()) null else lockEngines.values.any { it }
            }
        }
    }

    fun recordSystemUiEvent(sanitizedEvent: String) {
        mutableLastSystemUiEvent.value = sanitizedEvent
    }
}
