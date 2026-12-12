package com.auralock.lockscreen

import android.Manifest.permission.WRITE_SECURE_SETTINGS
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import com.auralock.media.MediaRepository
import com.auralock.media.MediaTrackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject

/**
 * Owns the lock screen clock properties AuraLock can change through
 * WRITE_SECURE_SETTINGS: the clock face seed color and the large/compact layout.
 *
 * Both follow the same media state. The color keeps the user's exact original value.
 * The hidden layout key is not readable by apps, so its baseline is assumed to be the
 * large clock (1), which AuraLock restores when no track is active.
 */
internal class AdaptiveClock(private val context: Context, private val scope: CoroutineScope) {
    private val preferences = context.getSharedPreferences("adaptive_clock_color", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val mutableEnabled = MutableStateFlow(preferences.getBoolean(ENABLED, true))
    private val mutableAvailable = MutableStateFlow(hasPermission())
    val enabled = mutableEnabled.asStateFlow()
    val available = mutableAvailable.asStateFlow()

    fun start() {
        startColor()
        startLayout()
    }

    private fun startColor() {
        val colors = MediaRepository.state.map { media ->
            refreshAccess()
            when (media) {
                MediaTrackState.Idle -> TrackColor.Idle
                is MediaTrackState.Active -> media.artwork?.let {
                    TrackColor.Ready(media.colors.primary, media.packageName)
                } ?: TrackColor.MissingArtwork(media.packageName)
            }
        }.distinctUntilChanged()
        scope.launch {
            combine(colors, enabled, available) { color, isEnabled, canWrite ->
                if (!canWrite) null else if (isEnabled) color else TrackColor.Idle
            }.distinctUntilChanged().collectLatest { color ->
                try {
                    when (color) {
                        is TrackColor.Ready -> applyColor(color.value, color.packageName)
                        TrackColor.Idle -> restoreColor()
                        is TrackColor.MissingArtwork -> {
                            Log.d(TAG, "No artwork for ${color.packageName}; keeping the clock color for now")
                            delay(ARTWORK_GRACE_MILLIS)
                            restoreColor()
                        }
                        null -> Unit
                    }
                } catch (_: SecurityException) {
                    refreshAccess()
                    Log.w(TAG, "Cannot access the system clock settings")
                } catch (_: JSONException) {
                    Log.w(TAG, "Cannot interpret the system clock settings")
                }
            }
        }
    }

    private fun startLayout() {
        val hasTrack = MediaRepository.state.map { it is MediaTrackState.Active }
            .distinctUntilChanged()
        scope.launch {
            combine(hasTrack, enabled, available) { active, isEnabled, canWrite ->
                canWrite && isEnabled && active
            }.distinctUntilChanged().collectLatest { compact ->
                try {
                    if (compact) applyCompactClock() else restoreClockLayout()
                } catch (_: SecurityException) {
                    refreshAccess()
                    Log.w(TAG, "Cannot access the lock screen clock size")
                }
            }
        }
    }

    fun refreshAccess() {
        mutableAvailable.value = hasPermission()
    }

    fun setEnabled(value: Boolean) {
        preferences.edit().putBoolean(ENABLED, value).apply()
        mutableEnabled.value = value
    }

    private fun hasPermission(): Boolean =
        context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun readClock(): String? = Settings.Secure.getString(resolver, CLOCK_SETTING)

    private fun applyColor(color: Int, packageName: String) {
        val current = readClock()
        val settings = if (current.isNullOrBlank()) JSONObject() else JSONObject(current)
        if (settings.optInt(SEED_COLOR) == color) return
        val override = settings.put(SEED_COLOR, color).toString()
        val saved = readOverride()
        val ownsCurrent = saved?.owns(current) == true
        val original = if (ownsCurrent) saved?.original else current

        // Persist both possible applied values before writing so process death cannot lose the baseline.
        val savedForRecovery = preferences.edit()
            .putString(ORIGINAL, original)
            .putString(APPLIED, override)
            .putString(PREVIOUS, current.takeIf { ownsCurrent })
            .commit()
        if (!savedForRecovery || readClock() != current) return
        if (Settings.Secure.putString(resolver, CLOCK_SETTING, override)) {
            preferences.edit().remove(PREVIOUS).apply()
            Log.d(TAG, "Clock color ${Integer.toHexString(color)} applied for $packageName")
        }
    }

    private fun restoreColor() {
        val saved = readOverride() ?: return
        // If the user edited the system clock, their new setting becomes the baseline.
        if (saved.owns(readClock()) && !Settings.Secure.putString(resolver, CLOCK_SETTING, saved.original)) {
            return
        }
        preferences.edit().remove(ORIGINAL).remove(APPLIED).remove(PREVIOUS).apply()
    }

    private fun readOverride(): ClockOverride? {
        val applied = preferences.getString(APPLIED, null) ?: return null
        return ClockOverride(preferences.getString(ORIGINAL, null), applied, preferences.getString(PREVIOUS, null))
    }

    /**
     * Settings.Secure.getInt() rejects this hidden key for apps even with
     * WRITE_SECURE_SETTINGS, so the current value cannot be read. The write itself is
     * allowed. Pixel ships with the large (double-line) clock enabled, so that value is
     * the baseline AuraLock restores when no track is active.
     */
    private fun applyCompactClock() {
        if (!preferences.contains(COMPACT_APPLIED)) {
            preferences.edit()
                .putInt(COMPACT_ORIGINAL, DOUBLE_LINE_DEFAULT)
                .putInt(COMPACT_APPLIED, COMPACT)
                .commit()
        }
        val written = try {
            Settings.Secure.putInt(resolver, DOUBLE_LINE_CLOCK, COMPACT)
        } catch (error: SecurityException) {
            Log.w(TAG, "Cannot write the compact clock value", error)
            false
        }
        if (written) {
            Log.d(TAG, "Compact clock requested for the active track")
        } else {
            preferences.edit().remove(COMPACT_ORIGINAL).remove(COMPACT_APPLIED).apply()
            Log.w(TAG, "The system rejected the compact clock value")
        }
    }

    private fun restoreClockLayout() {
        if (!preferences.contains(COMPACT_APPLIED)) return
        val original = preferences.getInt(COMPACT_ORIGINAL, DOUBLE_LINE_DEFAULT)
        val written = try {
            Settings.Secure.putInt(resolver, DOUBLE_LINE_CLOCK, original)
        } catch (error: SecurityException) {
            Log.w(TAG, "Cannot restore the clock layout", error)
            false
        }
        if (written) {
            preferences.edit().remove(COMPACT_ORIGINAL).remove(COMPACT_APPLIED).apply()
            Log.d(TAG, "Clock layout restored to $original")
        }
    }

    private data class ClockOverride(val original: String?, val applied: String, val previous: String?) {
        fun owns(current: String?): Boolean = current != null && (current == applied || current == previous)
    }

    private sealed interface TrackColor {
        data object Idle : TrackColor
        data class MissingArtwork(val packageName: String) : TrackColor
        data class Ready(val value: Int, val packageName: String) : TrackColor
    }

    private companion object {
        const val TAG = "AuraClock"
        const val CLOCK_SETTING = "lock_screen_custom_clock_face"
        const val DOUBLE_LINE_CLOCK = "lockscreen_use_double_line_clock"
        const val SEED_COLOR = "seedColor"
        const val ENABLED = "enabled"
        const val ORIGINAL = "original"
        const val APPLIED = "applied"
        const val PREVIOUS = "previous"
        const val COMPACT_ORIGINAL = "compact_original"
        const val COMPACT_APPLIED = "compact_applied"
        const val COMPACT = 0
        const val DOUBLE_LINE_DEFAULT = 1
        const val ARTWORK_GRACE_MILLIS = 300L
    }
}
