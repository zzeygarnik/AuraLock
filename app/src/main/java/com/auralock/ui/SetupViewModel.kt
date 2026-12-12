package com.auralock.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.auralock.AuraLockApplication
import com.auralock.storage.WallpaperStorage
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SetupViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AuraLockApplication
    private val storage = app.wallpaperStorage
    private val referenceStorage = app.referenceStorage
    val wallpaper = storage.wallpaper
    val reference = referenceStorage.wallpaper

    private val mutableWallpaperSave = MutableStateFlow(WallpaperSave.Ready)
    val wallpaperSave = mutableWallpaperSave.asStateFlow()
    private val mutableReferenceSave = MutableStateFlow(WallpaperSave.Ready)
    val referenceSave = mutableReferenceSave.asStateFlow()

    fun saveWallpaper(uri: Uri) = save(uri, storage, mutableWallpaperSave)

    fun saveReference(uri: Uri) = save(uri, referenceStorage, mutableReferenceSave)

    private fun save(
        uri: Uri,
        storage: WallpaperStorage,
        state: MutableStateFlow<WallpaperSave>,
    ) {
        if (state.value == WallpaperSave.Saving) return
        state.value = WallpaperSave.Saving
        viewModelScope.launch {
            state.value = try {
                storage.save(uri)
                WallpaperSave.Ready
            } catch (_: IOException) {
                WallpaperSave.Failed
            } catch (_: SecurityException) {
                WallpaperSave.Failed
            }
        }
    }
}

enum class WallpaperSave { Ready, Saving, Failed }
