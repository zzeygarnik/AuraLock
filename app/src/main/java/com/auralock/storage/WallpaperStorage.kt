package com.auralock.storage

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class WallpaperStorage(
    context: Context,
    applicationScope: CoroutineScope,
    directoryName: String = "fallback_wallpaper",
) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, directoryName)
    private val mutex = Mutex()
    private val mutableWallpaper = MutableStateFlow<File?>(null)

    val wallpaper: StateFlow<File?> = mutableWallpaper.asStateFlow()

    init {
        applicationScope.launch(Dispatchers.IO) {
            mutex.withLock {
                val latest = latestWallpaper()
                mutableWallpaper.value = latest
                removeOldFiles(latest)
            }
        }
    }

    suspend fun save(uri: Uri): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!directory.isDirectory && !directory.mkdirs()) {
                throw IOException("Could not create the wallpaper directory")
            }
            val generation = (latestWallpaper()?.generation ?: 0L) + 1
            val destination = File(directory, "wallpaper-$generation")
            val staging = File.createTempFile("pending-", ".tmp", directory)

            try {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("Could not open the selected image")
                input.use { source ->
                    FileOutputStream(staging).use { output ->
                        if (source.copyTo(output) == 0L) throw IOException("The selected image is empty")
                        output.fd.sync()
                    }
                }
                ensureActive()
                Files.move(staging.toPath(), destination.toPath(), ATOMIC_MOVE)
                mutableWallpaper.value = destination
                removeOldFiles(destination)
            } finally {
                staging.delete()
            }
        }
    }

    private fun latestWallpaper(): File? = directory.listFiles().orEmpty()
        .filter { it.isFile && it.generation != null }
        .maxByOrNull { it.generation ?: 0L }

    private fun removeOldFiles(current: File?) {
        directory.listFiles().orEmpty().filter {
            it.isFile && it != current && (it.generation != null || it.name.startsWith("pending-"))
        }.forEach { it.delete() }
    }

    private val File.generation: Long?
        get() = name.takeIf { it.startsWith("wallpaper-") }?.removePrefix("wallpaper-")?.toLongOrNull()
}
