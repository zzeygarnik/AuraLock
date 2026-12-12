package com.auralock

import android.app.Application
import com.auralock.lockscreen.AdaptiveClock
import com.auralock.lockscreen.LockscreenSettings
import com.auralock.storage.WallpaperStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AuraLockApplication : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val wallpaperStorage by lazy { WallpaperStorage(this, applicationScope) }
    val referenceStorage by lazy { WallpaperStorage(this, applicationScope, "lockscreen_reference") }
    val lockscreenSettings by lazy { LockscreenSettings(this) }
    internal val adaptiveClock by lazy { AdaptiveClock(this, applicationScope) }

    override fun onCreate() {
        super.onCreate()
        adaptiveClock.start()
    }
}
