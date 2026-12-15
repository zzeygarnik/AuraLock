package com.auralock.wallpaper

import android.app.KeyguardManager
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.os.Bundle
import android.service.wallpaper.WallpaperService
import android.util.Size
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import com.auralock.AuraLockApplication
import com.auralock.lockscreen.LockscreenSignalBus
import com.auralock.media.MediaRepository
import com.auralock.media.MediaTrackState
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AuraWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = AuraEngine()

    private inner class AuraEngine : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val choreographer = Choreographer.getInstance()
        private val renderer = WallpaperRenderer()
        private var collection: Job? = null
        private var geometryCollection: Job? = null
        private var viewport: Size? = null
        private var photoCache: CachedPhoto? = null
        private var framePending = false

        private var target: WallpaperScene = DEFAULT_SCENE
        private var displayed: WallpaperScene = target
        private var fade: Fade? = null
        private val frame = Choreographer.FrameCallback { time ->
            framePending = false
            drawFrame(time)
            if (fade == null && displayed != target) startFade(time)
            scheduleFrame()
        }
        private val settings get() = (application as AuraLockApplication).lockscreenSettings

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(false)
            syncLockWallpaperVisibility(isVisible)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            if (width <= 0 || height <= 0) return
            val size = Size(width, height)
            if (viewport != size) {
                val newSurface = viewport == null
                viewport = size
                observeScenes(showImmediately = newSurface)
                prepareRenderer()
            }
            drawFrame(System.nanoTime())
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            prepareRenderer()
            drawFrame(System.nanoTime())
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            syncLockWallpaperVisibility(visible)
            if (visible) {
                observeScenes(showImmediately = true)
                prepareRenderer()
                drawFrame(System.nanoTime())
                geometryCollection?.cancel()
                geometryCollection = scope.launch {
                    settings.geometry.collect {
                        prepareRenderer()
                        drawFrame(System.nanoTime())
                    }
                }
            } else {
                stopDrawing()
            }
        }

        override fun onWallpaperFlagsChanged(which: Int) {
            super.onWallpaperFlagsChanged(which)
            syncLockWallpaperVisibility(isVisible)
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            if (action == "android.wallpaper.keyguardgoingaway" && showsOnLockscreen()) {
                LockscreenSignalBus.keyguardGoingAway()
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onZoomChanged(zoom: Float) {
            super.onZoomChanged(zoom)
            if (showsOnLockscreen() && getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
                LockscreenSignalBus.updateZoom(zoom > 0.05f)
            }
        }

        private fun showsOnLockscreen() = !isPreview && (wallpaperFlags and WallpaperManager.FLAG_LOCK) != 0

        private fun syncLockWallpaperVisibility(visible: Boolean) {
            LockscreenSignalBus.updateLockWallpaper(this, showsOnLockscreen(), visible)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            viewport = null
            stopDrawing()
            renderer.clear()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            LockscreenSignalBus.unregisterLockWallpaper(this)
            stopDrawing()
            scope.cancel()
            renderer.clear()
            super.onDestroy()
        }

        private fun observeScenes(showImmediately: Boolean) {
            collection?.cancel()
            val size = viewport ?: return
            val photos = (application as AuraLockApplication).wallpaperStorage.wallpaper
            val placeholder = WallpaperScene.Placeholder.from(displayContext ?: this@AuraWallpaperService)
            fun trackScene(media: MediaTrackState) = (media as? MediaTrackState.Active)?.wallpaperScene(placeholder)

            if (showImmediately) {
                val cached = photoCache?.takeIf { it.size == size && it.file == photos.value }
                target = trackScene(MediaRepository.state.value)
                    ?: cached?.bitmap?.let { WallpaperScene.Photo(it) }
                    ?: DEFAULT_SCENE
                displayed = target
                fade = null
                cancelFrame()
            }
            if (!isVisible) return

            val covers = MediaRepository.state.map(::trackScene).distinctUntilChanged()
            collection = scope.launch {
                combine(covers, photos, ::SceneSource).collectLatest { (track, file) ->
                    // Track metadata can arrive before its scaled artwork and palette.
                    if (track is WallpaperScene.Placeholder && target is WallpaperScene.Cover) {
                        delay(ARTWORK_GRACE_MILLIS)
                    }
                    val scene = track ?: file?.let { photoFor(it, size) }?.let { WallpaperScene.Photo(it) } ?: DEFAULT_SCENE
                    if (scene != target) {
                        target = scene
                        if (fade == null) startFade(System.nanoTime())
                        scheduleFrame()
                    }
                }
            }
        }

        private suspend fun photoFor(file: File, size: Size): Bitmap? {
            val cached = photoCache
            if (cached?.file == file && cached.size == size) return cached.bitmap
            val bitmap = decodeWallpaper(file, size)
            photoCache = CachedPhoto(file, size, bitmap)
            return bitmap
        }

        private fun scheduleFrame() {
            if (fade == null || framePending || !isVisible || viewport == null) return
            framePending = true
            choreographer.postFrameCallback(frame)
        }

        private fun cancelFrame() {
            if (framePending) choreographer.removeFrameCallback(frame)
            framePending = false
        }

        private fun stopDrawing() {
            collection?.cancel()
            collection = null
            geometryCollection?.cancel()
            geometryCollection = null
            cancelFrame()
            displayed = target
            fade = null
            renderer.clear()
        }

        private fun startFade(time: Long) {
            if (!isVisible || viewport == null || displayed == target) return
            fade = Fade(target, time)
            prepareRenderer()
        }

        private fun prepareRenderer() {
            val size = viewport ?: return
            val density = (displayContext ?: this@AuraWallpaperService).resources.displayMetrics.density
            renderer.prepare(displayed, fade?.scene, size.width, size.height,
                density, settings.geometry.value)
        }

        private fun drawFrame(time: Long) {
            val holder = surfaceHolder
            if (viewport == null || !holder.surface.isValid) return

            val current = fade
            val progress = current?.let { ((time - it.start) / FADE_NANOS).coerceIn(0f, 1f) } ?: 0f
            if (current != null && progress >= 1f) {
                displayed = current.scene
                fade = null
                renderer.finishTransition()
            }

            val canvas: Canvas? = try {
                holder.lockHardwareCanvas()
            } catch (_: IllegalStateException) {
                return
            } catch (_: IllegalArgumentException) {
                return
            } catch (_: Surface.OutOfResourcesException) {
                return
            }
            if (canvas == null) return
            try {
                val opacity = progress * progress * (3f - 2f * progress)
                renderer.draw(canvas, opacity)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }

        }
    }

    private data class SceneSource(val track: WallpaperScene?, val file: File?)
    private data class CachedPhoto(val file: File, val size: Size, val bitmap: Bitmap?)
    private data class Fade(val scene: WallpaperScene, val start: Long)

    private companion object {
        val DEFAULT_SCENE = WallpaperScene.Idle
        const val FADE_NANOS = 350_000_000f
        const val ARTWORK_GRACE_MILLIS = 180L
    }
}

private suspend fun decodeWallpaper(file: File, viewport: Size): Bitmap? = withContext(Dispatchers.IO) {
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val source = info.size
            val fill = maxOf(viewport.width.toFloat() / source.width, viewport.height.toFloat() / source.height)
            val textureLimit = 4096f / maxOf(source.width, source.height)
            val scale = minOf(1f, fill, textureLimit)
            if (scale < 1f) {
                decoder.setTargetSize(
                    (source.width * scale).roundToInt().coerceAtLeast(1),
                    (source.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
    } catch (_: IOException) {
        null
    }
}
