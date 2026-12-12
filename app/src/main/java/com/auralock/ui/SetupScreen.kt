package com.auralock.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.auralock.R
import com.auralock.color.ExtractedPalette
import com.auralock.lockscreen.LockscreenGeometry
import com.auralock.media.MediaTrackState
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SetupScreen(
    notificationAccess: Boolean,
    wallpaper: File?,
    wallpaperSave: WallpaperSave,
    media: MediaTrackState,
    overlayAccess: Boolean,
    adaptiveClockEnabled: Boolean,
    adaptiveClockAvailable: Boolean,
    geometry: LockscreenGeometry,
    lastSystemUiEvent: String?,
    openNotificationSettings: () -> Unit,
    pickWallpaper: () -> Unit,
    previewWallpaper: () -> Unit,
    openAccessibilitySettings: () -> Unit,
    setAdaptiveClockEnabled: (Boolean) -> Unit,
    updateGeometry: (LockscreenGeometry) -> Unit,
    openLayoutEditor: () -> Unit,
) {
    Scaffold { insets ->
        Box(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                    Button(onClick = previewWallpaper) { Text(stringResource(R.string.preview_live_wallpaper)) }
                }
                NotificationAccess(notificationAccess, openNotificationSettings)
                OverlayAccess(overlayAccess, openAccessibilitySettings)
                AdaptiveClockSetting(adaptiveClockEnabled, adaptiveClockAvailable, setAdaptiveClockEnabled)
                FallbackWallpaper(wallpaper, wallpaperSave, pickWallpaper)
                HorizontalDivider()
                GeometryControls(geometry, updateGeometry, openLayoutEditor)
                HorizontalDivider()
                LiveMedia(media, lastSystemUiEvent)
            }
        }
    }
}

@Composable
private fun AdaptiveClockSetting(enabled: Boolean, available: Boolean, setEnabled: (Boolean) -> Unit) {
    val checked = enabled && available
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = available, role = Role.Switch, onValueChange = setEnabled),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.adaptive_clock_color), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (available) R.string.adaptive_clock_description else R.string.adaptive_clock_permission),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = available)
    }
}

@Composable
private fun NotificationAccess(granted: Boolean, openSettings: () -> Unit) {
    AccessCard(
        R.string.notification_access,
        if (granted) R.string.access_granted else R.string.access_required,
        R.string.open_settings,
        openSettings,
    )
}

@Composable
private fun OverlayAccess(granted: Boolean, openSettings: () -> Unit) {
    AccessCard(
        R.string.accessibility_overlay,
        if (granted) R.string.access_granted else R.string.overlay_access_required,
        R.string.open_accessibility_settings,
        openSettings,
    )
}

@Composable
private fun AccessCard(title: Int, status: Int, action: Int, openSettings: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(status),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = openSettings) { Text(stringResource(action)) }
        }
    }
}

@Composable
private fun GeometryControls(geometry: LockscreenGeometry, update: (LockscreenGeometry) -> Unit, openEditor: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.lockscreen_layout), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = openEditor) { Text(stringResource(R.string.visual_layout_editor)) }
        GeometrySlider(R.string.cover_side_inset, geometry.sideInset, LockscreenGeometry.SIDE_RANGE) {
            update(geometry.copy(sideInset = it))
        }
        GeometrySlider(R.string.cover_top_inset, geometry.coverTop, LockscreenGeometry.COVER_RANGE) {
            update(geometry.copy(coverTop = it))
        }
        GeometrySlider(R.string.info_bottom_inset, geometry.infoBottom, LockscreenGeometry.INFO_RANGE) {
            update(geometry.copy(infoBottom = it))
        }
        GeometrySlider(
            R.string.controls_vertical_offset,
            geometry.controlsOffsetDp,
            LockscreenGeometry.CONTROLS_RANGE,
            unit = R.string.geometry_dp,
            multiplier = 1,
        ) {
            update(geometry.copy(controlsOffsetDp = it))
        }
    }
}

@Composable
private fun GeometrySlider(
    label: Int,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: Int = R.string.geometry_percent,
    multiplier: Int = 100,
    update: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(stringResource(unit, (value * multiplier).roundToInt()), style = MaterialTheme.typography.labelLarge)
    }
    Slider(value, onValueChange = update, valueRange = range,
        steps = ((range.endInclusive - range.start) * multiplier).roundToInt() - 1)
}

@Composable
private fun FallbackWallpaper(file: File?, save: WallpaperSave, pick: () -> Unit) {
    val preview by produceState<Bitmap?>(null, file) {
        value = null
        value = file?.let { decodePreview(it) }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.fallback_wallpaper), style = MaterialTheme.typography.titleMedium)
            val status = when {
                save == WallpaperSave.Saving -> R.string.wallpaper_saving
                save == WallpaperSave.Failed -> R.string.wallpaper_save_failed
                file == null -> R.string.wallpaper_empty
                else -> R.string.wallpaper_saved
            }
            Text(
                stringResource(status),
                style = MaterialTheme.typography.bodyMedium,
                color = if (save == WallpaperSave.Failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = pick, enabled = save != WallpaperSave.Saving) {
                Text(stringResource(if (file == null) R.string.choose_photo else R.string.replace_photo))
            }
        }
        preview?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = stringResource(R.string.wallpaper_preview),
                modifier = Modifier.size(width = 78.dp, height = 116.dp).clip(MaterialTheme.shapes.medium),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

private suspend fun decodePreview(file: File): Bitmap? = withContext(Dispatchers.IO) {
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val size = info.size
            val longestEdge = maxOf(size.width, size.height)
            if (longestEdge > 480) {
                val ratio = 480f / longestEdge
                decoder.setTargetSize(
                    (size.width * ratio).roundToInt().coerceAtLeast(1),
                    (size.height * ratio).roundToInt().coerceAtLeast(1),
                )
            }
        }
    } catch (_: IOException) {
        null
    }
}

@Composable
private fun LiveMedia(media: MediaTrackState, lastSystemUiEvent: String?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.live_media_debug),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
            )
            StateLabel(media is MediaTrackState.Active)
        }
        Text(
            stringResource(R.string.last_system_ui_event, lastSystemUiEvent ?: stringResource(R.string.no_system_ui_event)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when (media) {
            MediaTrackState.Idle -> Text(
                stringResource(R.string.no_media_session),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            is MediaTrackState.Active -> {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        media.title.ifBlank { stringResource(R.string.unknown_title) },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        media.artist.ifBlank { stringResource(R.string.unknown_artist) },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(media.packageName, style = MaterialTheme.typography.bodySmall)
                    Text(
                        stringResource(if (media.isPlaying) R.string.playing else R.string.paused),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                val artwork = media.artwork
                if (artwork != null) {
                    Text(media.artworkDebugInfo, style = MaterialTheme.typography.bodySmall)
                    Image(
                        artwork.asImageBitmap(),
                        contentDescription = stringResource(R.string.track_artwork),
                        modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Text(
                        stringResource(R.string.artwork_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PaletteSwatches(media.colors)
            }
        }
    }
}

@Composable
private fun StateLabel(active: Boolean) {
    Surface(
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Text(
            stringResource(if (active) R.string.active else R.string.idle),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun PaletteSwatches(palette: ExtractedPalette) {
    val swatches = listOf(
        R.string.primary to palette.primary,
        R.string.secondary to palette.secondary,
        R.string.accent to palette.accent,
        R.string.background to palette.background,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.palette), style = MaterialTheme.typography.titleMedium)
        swatches.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, color) in pair) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier.size(24.dp).background(Color(color), CircleShape)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                        )
                        Column {
                            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
                            Text(
                                String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
