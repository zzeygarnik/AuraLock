package com.auralock.lockscreen

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockscreenSignalBusTest {
    private val engines = mutableListOf<Any>()

    private fun newEngine(): Any = Any().also(engines::add)

    @After
    fun tearDown() {
        engines.forEach(LockscreenSignalBus::unregisterLockWallpaper)
        engines.clear()
        LockscreenSignalBus.resetForLockscreen()
    }

    @Test
    fun tracksLockWallpaperVisibilityAcrossOcclusionAndReturn() {
        val lockEngine = newEngine()
        assertNull(LockscreenSignalBus.lockWallpaperVisible.value)

        LockscreenSignalBus.updateLockWallpaper(lockEngine, isLockEngine = true, visible = false)
        assertEquals(false, LockscreenSignalBus.lockWallpaperVisible.value)

        LockscreenSignalBus.updateLockWallpaper(lockEngine, isLockEngine = true, visible = true)
        assertEquals(true, LockscreenSignalBus.lockWallpaperVisible.value)

        // Camera opens over keyguard: wallpaper engine becomes invisible.
        LockscreenSignalBus.updateLockWallpaper(lockEngine, isLockEngine = true, visible = false)
        assertEquals(false, LockscreenSignalBus.lockWallpaperVisible.value)

        // Returning to lockscreen restores visibility.
        LockscreenSignalBus.updateLockWallpaper(lockEngine, isLockEngine = true, visible = true)
        assertEquals(true, LockscreenSignalBus.lockWallpaperVisible.value)
    }

    @Test
    fun previewEngineDoesNotClobberActiveLockEngineVisibility() {
        val lockEngine = newEngine()
        val previewEngine = newEngine()

        LockscreenSignalBus.updateLockWallpaper(lockEngine, isLockEngine = true, visible = true)
        LockscreenSignalBus.updateLockWallpaper(previewEngine, isLockEngine = false, visible = false)
        assertEquals(true, LockscreenSignalBus.lockWallpaperVisible.value)

        LockscreenSignalBus.unregisterLockWallpaper(previewEngine)
        assertEquals(true, LockscreenSignalBus.lockWallpaperVisible.value)
    }

    @Test
    fun resetForLockscreenDoesNotOverwriteWallpaperVisibility() {
        val lockEngine = newEngine()
        LockscreenSignalBus.updateLockWallpaper(lockEngine, isLockEngine = true, visible = false)
        LockscreenSignalBus.keyguardGoingAway()
        LockscreenSignalBus.updateZoom(true)

        LockscreenSignalBus.resetForLockscreen()

        assertFalse(LockscreenSignalBus.wallpaperSignals.value.keyguardLeaving)
        assertFalse(LockscreenSignalBus.wallpaperSignals.value.zoomed)
        assertEquals(false, LockscreenSignalBus.lockWallpaperVisible.value)
    }

    @Test
    fun multipleLockEnginesRemainVisibleIfAnyIsVisible() {
        val oldEngine = newEngine()
        val newEngine = newEngine()

        LockscreenSignalBus.updateLockWallpaper(oldEngine, isLockEngine = true, visible = true)
        LockscreenSignalBus.updateLockWallpaper(newEngine, isLockEngine = true, visible = false)
        assertEquals(true, LockscreenSignalBus.lockWallpaperVisible.value)

        LockscreenSignalBus.unregisterLockWallpaper(oldEngine)
        assertEquals(false, LockscreenSignalBus.lockWallpaperVisible.value)

        LockscreenSignalBus.unregisterLockWallpaper(newEngine)
        assertNull(LockscreenSignalBus.lockWallpaperVisible.value)
        assertTrue(true)
    }
}
