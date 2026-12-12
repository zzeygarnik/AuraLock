package com.auralock

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.auralock.media.MediaRepository
import com.auralock.lockscreen.LockscreenSignalBus
import com.auralock.overlay.AuraLockOverlayService
import com.auralock.ui.AuraLockTheme
import com.auralock.ui.LayoutEditorScreen
import com.auralock.ui.SetupScreen
import com.auralock.ui.SetupViewModel
import com.auralock.wallpaper.AuraWallpaperService
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val setupViewModel by viewModels<SetupViewModel>()
    private val notificationAccess = MutableStateFlow(false)
    private val overlayAccess = MutableStateFlow(false)
    private val lockscreenSettings get() = (application as AuraLockApplication).lockscreenSettings
    private val adaptiveClock get() = (application as AuraLockApplication).adaptiveClock
    private val wallpaperPicker = registerForActivityResult(PickVisualMedia()) { uri ->
        uri?.let(setupViewModel::saveWallpaper)
    }
    private val referencePicker = registerForActivityResult(PickVisualMedia()) { uri ->
        uri?.let(setupViewModel::saveReference)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AuraLockTheme {
                var editorOpen by rememberSaveable { mutableStateOf(false) }
                val media by MediaRepository.state.collectAsStateWithLifecycle()
                if (editorOpen) {
                    BackHandler { editorOpen = false }
                    DisposableEffect(Unit) {
                        val controller = WindowCompat.getInsetsController(window, window.decorView)
                        val previousBehavior = controller.systemBarsBehavior
                        val previousCutout = window.attributes.layoutInDisplayCutoutMode
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        }
                        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        controller.hide(WindowInsetsCompat.Type.systemBars())
                        onDispose {
                            controller.systemBarsBehavior = previousBehavior
                            controller.show(WindowInsetsCompat.Type.systemBars())
                            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = previousCutout }
                        }
                    }
                    LayoutEditorScreen(
                        settings = lockscreenSettings,
                        media = media,
                        reference = setupViewModel.reference.collectAsStateWithLifecycle().value,
                        referenceSave = setupViewModel.referenceSave.collectAsStateWithLifecycle().value,
                        pickReference = { referencePicker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                        done = { editorOpen = false },
                    )
                } else SetupScreen(
                    notificationAccess = notificationAccess.collectAsStateWithLifecycle().value,
                    wallpaper = setupViewModel.wallpaper.collectAsStateWithLifecycle().value,
                    wallpaperSave = setupViewModel.wallpaperSave.collectAsStateWithLifecycle().value,
                    media = media,
                    overlayAccess = overlayAccess.collectAsStateWithLifecycle().value,
                    adaptiveClockEnabled = adaptiveClock.enabled.collectAsStateWithLifecycle().value,
                    adaptiveClockAvailable = adaptiveClock.available.collectAsStateWithLifecycle().value,
                    geometry = lockscreenSettings.geometry.collectAsStateWithLifecycle().value,
                    lastSystemUiEvent = LockscreenSignalBus.lastSystemUiEvent.collectAsStateWithLifecycle().value,
                    openNotificationSettings = {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    pickWallpaper = { wallpaperPicker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                    previewWallpaper = ::openWallpaperPreview,
                    openAccessibilitySettings = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    setAdaptiveClockEnabled = adaptiveClock::setEnabled,
                    updateGeometry = lockscreenSettings::update,
                    openLayoutEditor = { editorOpen = true },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        adaptiveClock.refreshAccess()
        notificationAccess.value = packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
        val overlay = ComponentName(this, AuraLockOverlayService::class.java)
        overlayAccess.value = getSystemService(AccessibilityManager::class.java)
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any { ComponentName.unflattenFromString(it.id) == overlay } == true
    }

    private fun openWallpaperPreview() {
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, AuraWallpaperService::class.java),
        )
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.live_wallpaper_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    }
}
