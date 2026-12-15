package com.auralock.overlay

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import com.auralock.AuraLockApplication
import com.auralock.lockscreen.LockscreenLayout
import com.auralock.lockscreen.LockscreenSignalBus
import com.auralock.media.MediaRepository
import com.auralock.media.MediaTrackState
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AuraLockOverlayService : AccessibilityService() {
    private val windows by lazy { checkNotNull(getSystemService(WindowManager::class.java)) }
    private val keyguard by lazy { checkNotNull(getSystemService(KeyguardManager::class.java)) }
    private val power by lazy { checkNotNull(getSystemService(PowerManager::class.java)) }
    private val settings get() = (application as AuraLockApplication).lockscreenSettings
    private val curve = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    private var scope: CoroutineScope? = null
    private var timer: Job? = null
    private var outsideTimeout: Job? = null
    private var panels: Panels? = null
    private var receiverRegistered = false
    private var visible = false
    private var requestedUnlock = false
    private var awaitingRelock = false
    private var systemSurface = SystemSurface.LOCKSCREEN
    private var pixelPinLayoutChanges = 0
    private var pixelBackWindow = -1
    private val isPixel = Build.MANUFACTURER.equals("Google", ignoreCase = true)

    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    requestedUnlock = true
                    cancelOutsideTimeout()
                    hide(animate = false)
                }
                Intent.ACTION_USER_PRESENT -> {
                    requestedUnlock = true
                    awaitingRelock = true
                    cancelOutsideTimeout()
                    hide(animate = true)
                }
                Intent.ACTION_SCREEN_ON -> enterLockscreen()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (scope != null) return
        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = serviceScope
        awaitingRelock = !keyguard.isKeyguardLocked
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenEvents, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
        serviceScope.launch { MediaRepository.state.collect { refresh() } }
        serviceScope.launch { settings.geometry.collect { refresh() } }
        serviceScope.launch { LockscreenSignalBus.wallpaperSignals.collect { refresh() } }
        serviceScope.launch {
            LockscreenSignalBus.lockWallpaperVisible.collect { visible ->
                if (visible == false) {
                    // Occluded lockscreen (e.g., Camera) or screen off: drop stale transient state.
                    systemSurface = SystemSurface.LOCKSCREEN
                    pixelBackWindow = -1
                    cancelOutsideTimeout()
                }
                refresh()
            }
        }
        serviceScope.launch {
            LockscreenSignalBus.lockWallpaperShown.collect {
                // Keyguard can appear while the display stays interactive, with no SCREEN_ON broadcast.
                if (awaitingRelock && power.isInteractive && keyguard.isKeyguardLocked) {
                    if (isDebuggable()) Log.d(TAG, "Lock wallpaper visible after unlock; restoring controls")
                    enterLockscreen()
                }
            }
        }
    }

    private fun enterLockscreen() {
        requestedUnlock = false
        awaitingRelock = false
        systemSurface = SystemSurface.LOCKSCREEN
        pixelBackWindow = -1
        cancelOutsideTimeout()
        LockscreenSignalBus.resetForLockscreen()
        refresh()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName != SYSTEM_UI || requestedUnlock || !power.isInteractive || !keyguard.isKeyguardLocked) return
        val className = event.className?.toString()?.take(160).orEmpty()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            // On Pixel the PIN layout can be inserted into the existing SystemUI window.
            if (isPixel && outsideTimeout != null && className == "android.widget.LinearLayout" &&
                event.contentChangeTypes == AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE &&
                ++pixelPinLayoutChanges >= 2
            ) {
                applySystemSurface(SystemSurface.CREDENTIALS, "Pixel PIN layout")
            }
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val classifierInput = buildString {
            append(className.substringAfterLast('.'))
            event.text.forEach {
                append(' ')
                append(it?.take(160))
            }
            append(' ')
            append(event.contentDescription?.take(160))
        }
        val surface = when {
            BOUNCER.containsMatchIn(classifierInput) -> SystemSurface.CREDENTIALS
            SHADE.containsMatchIn(classifierInput) -> SystemSurface.SHADE
            LOCK.containsMatchIn(classifierInput) -> SystemSurface.LOCKSCREEN
            else -> classifyPixelReturn(event, className)
        }
        // Keep only the class and classification. Event text can contain sensitive system UI.
        val safeClassName = className.filter { it.isLetterOrDigit() || it in "._$" }
        val eventLabel = "${safeClassName.ifBlank { SYSTEM_UI }} · ${surface.name}"
        LockscreenSignalBus.recordSystemUiEvent(eventLabel)
        if (isDebuggable()) Log.d(TAG, "SystemUI window: $eventLabel · id=${event.windowId} · changes=${event.contentChangeTypes}")
        if (surface != SystemSurface.OTHER) applySystemSurface(surface, eventLabel)
    }

    private fun classifyPixelReturn(event: AccessibilityEvent, className: String): SystemSurface {
        if (!isPixel || systemSurface != SystemSurface.CREDENTIALS ||
            event.contentChangeTypes != AccessibilityEvent.CONTENT_CHANGE_TYPE_UNDEFINED ||
            event.text.any { !it.isNullOrBlank() } || !event.contentDescription.isNullOrBlank()
        ) return SystemSurface.OTHER

        // The back gesture reports a transient View followed by the reused lockscreen FrameLayout.
        if (className == "android.view.View") pixelBackWindow = event.windowId
        if (className == "android.widget.FrameLayout" && pixelBackWindow == event.windowId) {
            return SystemSurface.LOCKSCREEN
        }
        return SystemSurface.OTHER
    }

    private fun applySystemSurface(surface: SystemSurface, signal: String) {
        pixelBackWindow = -1
        systemSurface = surface
        cancelOutsideTimeout()
        if (isDebuggable()) Log.d(TAG, "SystemUI surface ${surface.name} · $signal")
        refresh()
    }

    private fun cancelOutsideTimeout() {
        outsideTimeout?.cancel()
        outsideTimeout = null
        pixelPinLayoutChanges = 0
    }

    private fun isDebuggable() = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    override fun onInterrupt() {
        requestedUnlock = true
        cancelOutsideTimeout()
        hide(animate = false)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun refresh() {
        val track = MediaRepository.state.value as? MediaTrackState.Active
        if (scope == null || track == null || !allowsControls()) {
            val wallpaperHidden = LockscreenSignalBus.lockWallpaperVisible.value == false
            hide(animate = power.isInteractive && !wallpaperHidden)
            return
        }
        val metrics = windows.maximumWindowMetrics
        val bounds = metrics.bounds
        val gestureInset = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.navigationBars() or WindowInsets.Type.mandatorySystemGestures(),
        ).bottom
        val density = resources.displayMetrics.density
        val geometry = settings.geometry.value
        val layout = geometry.layout(bounds.width(), bounds.height(), density, gestureInset)
        if (layout.infoWidth < (210f * density * geometry.infoScale).roundToInt() || layout.controlsBottom == null) {
            hide(animate = true)
            return
        }
        val pair = panels ?: attach(layout, layout.controlsBottom) ?: return
        pair.info.resize(geometry)
        pair.controls.resize(geometry)
        updateLayout(pair.infoWindow, layout.infoWidth, layout.infoBottom)
        updateLayout(pair.controlsWindow, WindowManager.LayoutParams.WRAP_CONTENT, layout.controlsBottom)
        pair.info.bind(track)
        pair.controls.bind(track.isPlaying)
        if (!visible) show(pair)
        updateTimer()
    }

    private fun allowsControls(): Boolean {
        val signal = LockscreenSignalBus.wallpaperSignals.value
        val wallpaperVisible = LockscreenSignalBus.lockWallpaperVisible.value != false
        return power.isInteractive && keyguard.isKeyguardLocked && !requestedUnlock &&
            wallpaperVisible && systemSurface == SystemSurface.LOCKSCREEN &&
            outsideTimeout == null && !signal.keyguardLeaving && !signal.zoomed
    }

    private fun attach(layout: LockscreenLayout, controlsBottom: Int): Panels? {
        val canTouch = { visible && allowsControls() }
        val info = PlaybackInfo(this, canTouch, ::onOutsideInteraction).apply { visibility = View.GONE }
        val controls = PlaybackControls(this, canTouch).apply { visibility = View.GONE }
        val infoWindow = OverlayWindow(info, windowParams("AuraLock track info", layout.infoWidth, layout.infoBottom))
        val controlsWindow = OverlayWindow(
            controls,
            windowParams("AuraLock controls", WindowManager.LayoutParams.WRAP_CONTENT, controlsBottom),
        )
        try {
            // The outside-touch watcher sits below both touch targets. A media button tap
            // is then delivered to the upper window without also looking like a system gesture.
            windows.addView(info, infoWindow.params)
            windows.addView(controls, controlsWindow.params)
        } catch (error: WindowManager.BadTokenException) {
            if (info.parent != null) windows.removeViewImmediate(info)
            Log.w(TAG, "Could not attach the lock screen overlay", error)
            return null
        }
        return Panels(info, controls, infoWindow, controlsWindow).also { panels = it }
    }

    private fun windowParams(name: String, windowWidth: Int, bottom: Int) = WindowManager.LayoutParams(
            windowWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = bottom
            setFitInsetsTypes(0)
            title = name
        }

    private fun updateLayout(window: OverlayWindow, windowWidth: Int, bottom: Int) {
        val params = window.params
        if (params.width == windowWidth && params.y == bottom) return
        params.width = windowWidth
        params.y = bottom
        windows.updateViewLayout(window.view, params)
    }

    private fun setTouchable(pair: Panels, touchable: Boolean) {
        val commonFlags = if (touchable) BASE_FLAGS else BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        setFlags(pair.infoWindow, if (touchable) commonFlags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH else commonFlags)
        setFlags(pair.controlsWindow, commonFlags)
    }

    private fun setFlags(window: OverlayWindow, flags: Int) {
        if (window.params.flags == flags) return
        window.params.flags = flags
        windows.updateViewLayout(window.view, window.params)
    }

    private fun onOutsideInteraction() {
        if (!visible) return
        // Disable touch before giving SystemUI time to report a PIN or shade transition.
        outsideTimeout = scope?.launch {
            delay(OUTSIDE_SETTLE_MS)
            outsideTimeout = null
            pixelPinLayoutChanges = 0
            refresh()
        }
        hide(animate = true)
    }

    private fun show(pair: Panels) {
        visible = true
        pair.views.forEach { view ->
            view.animate().cancel()
            if (view.visibility != View.VISIBLE) {
                view.alpha = 0f
                view.scaleX = HIDDEN_SCALE
                view.scaleY = HIDDEN_SCALE
            }
            view.visibility = View.VISIBLE
        }
        setTouchable(pair, true)
        pair.info.setPlaybackVisible(true)
        pair.views.forEach { it.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(curve).start() }
    }

    private fun hide(animate: Boolean) {
        val pair = panels
        if (pair != null) setTouchable(pair, false)
        timer?.cancel()
        timer = null
        if (pair == null) return
        if (!animate) {
            visible = false
            pair.info.setPlaybackVisible(false)
            pair.views.forEach {
                it.animate().cancel()
                it.visibility = View.GONE
            }
            return
        }
        if (!visible) return
        visible = false
        pair.info.setPlaybackVisible(false)
        pair.views.forEach { view ->
            view.animate().cancel()
            view.animate().alpha(0f).scaleX(HIDDEN_SCALE).scaleY(HIDDEN_SCALE)
                .setDuration(150).setInterpolator(curve).withEndAction {
                    if (!visible) view.visibility = View.GONE
                }.start()
        }
    }

    private fun updateTimer() {
        if (!shouldTick()) {
            timer?.cancel()
            timer = null
        } else if (timer?.isActive != true) {
            timer = scope?.launch {
                while (isActive && shouldTick()) {
                    delay(panels?.info?.nextProgressDelayMs() ?: 1_000L)
                    if (shouldTick()) panels?.info?.updateProgress()
                }
            }
        }
    }

    private fun shouldTick() = visible && allowsControls() &&
        (MediaRepository.state.value as? MediaTrackState.Active)?.let { it.isPlaying && it.durationMs > 0L } == true

    private fun disconnect() {
        cancelOutsideTimeout()
        scope?.cancel()
        scope = null
        if (receiverRegistered) {
            unregisterReceiver(screenEvents)
            receiverRegistered = false
        }
        hide(animate = false)
        panels?.views?.forEach { windows.removeViewImmediate(it) }
        panels = null
    }

    private data class OverlayWindow(val view: View, val params: WindowManager.LayoutParams)

    private class Panels(
        val info: PlaybackInfo,
        val controls: PlaybackControls,
        val infoWindow: OverlayWindow,
        val controlsWindow: OverlayWindow,
    ) {
        val views = listOf(info, controls)
    }

    private enum class SystemSurface { CREDENTIALS, SHADE, LOCKSCREEN, OTHER }

    private companion object {
        const val TAG = "AuraLockOverlay"
        const val SYSTEM_UI = "com.android.systemui"
        const val HIDDEN_SCALE = 0.94f
        const val OUTSIDE_SETTLE_MS = 750L
        const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val BOUNCER = Regex("bouncer|(?:keyguard|pin|password|pattern|security|unlock)(?:pin|password|pattern|security|entry|view)|\\b(?:pin|password|pattern|security|unlock)\\b|парол[ьяь]|графический ключ|разблокиров", RegexOption.IGNORE_CASE)
        val SHADE = Regex("quick[ _-]?settings|notification shade|notificationshade|qs(?:panel|container)|шторк|быстрые настройки", RegexOption.IGNORE_CASE)
        val LOCK = Regex("keyguard|lockscreen|lock screen|экран блокировки", RegexOption.IGNORE_CASE)
    }
}
