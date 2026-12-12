package com.auralock.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets as ComposeInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.auralock.R
import com.auralock.color.PaletteExtractor
import com.auralock.lockscreen.LockscreenGeometry
import com.auralock.lockscreen.LockscreenLayout
import com.auralock.lockscreen.LockscreenSettings
import com.auralock.media.MediaTrackState
import com.auralock.overlay.PlaybackControls
import com.auralock.overlay.PlaybackInfo
import com.auralock.wallpaper.WallpaperRenderer
import com.auralock.wallpaper.WallpaperScene
import com.auralock.wallpaper.wallpaperScene
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Element(val label: Int) {
    Cover(R.string.editor_cover),
    Info(R.string.editor_info),
    Controls(R.string.editor_controls),
}

@Composable
fun LayoutEditorScreen(
    settings: LockscreenSettings,
    media: MediaTrackState,
    reference: File?,
    referenceSave: WallpaperSave,
    pickReference: () -> Unit,
    done: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(Element.Cover) }
    var hudAtTop by rememberSaveable { mutableStateOf(true) }
    var hudExpanded by rememberSaveable { mutableStateOf(true) }
    var opacity by rememberSaveable { mutableFloatStateOf(settings.referenceOpacity) }
    val geometry by settings.geometry.collectAsStateWithLifecycle()
    val track = media as? MediaTrackState.Active
    val sample = sampleTrack()
    val previewTrack = track ?: sample
    val context = LocalContext.current
    val previewScene = previewTrack.wallpaperScene(WallpaperScene.Placeholder.from(context))
    val windowManager = checkNotNull(context.getSystemService(WindowManager::class.java))
    val navigationInsets = windowManager.maximumWindowMetrics.windowInsets
        .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars() or WindowInsets.Type.mandatorySystemGestures())
    val renderer = remember { WallpaperRenderer() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val hudMaxHeight = maxHeight * 0.68f
        val density = LocalDensity.current.density
        val layout = remember(geometry, width, height, density, navigationInsets.bottom) {
            geometry.layout(width, height, density, navigationInsets.bottom)
        }
        val coverY = layout.coverTop.roundToInt()
        val infoHeight = geometry.infoHeightPx(density, previewTrack.durationMs > 0L)
        val infoY = height - layout.infoBottom - infoHeight
        val controlsY = layout.controlsBottom?.let { height - it - layout.controlsHeight }
        val decodedReference by produceState<Result<Bitmap>?>(null, reference, width, height) {
            value = null
            if (reference != null) {
                value = decodeReference(reference, maxOf(width, height).coerceIn(1, 4096))
            }
        }
        val screenshot = decodedReference?.getOrNull()

        Canvas(Modifier.matchParentSize()) {
            if (width > 0 && height > 0) {
                renderer.prepare(previewScene, null, width, height, density, geometry)
                drawIntoCanvas { renderer.draw(it.nativeCanvas, 0f) }
            }
        }
        screenshot?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.FillBounds,
                alpha = opacity,
            )
        }

        if (layout.width > 0) {
            EditorTarget(
                Element.Cover, selected, frame(width, layout.width, coverY, layout.width),
                { selected = Element.Cover },
                { delta ->
                    val current = settings.geometry.value
                    val nextTop = (coverY + delta) / height
                    val topLimit = current.copy(coverTop = LockscreenGeometry.COVER_RANGE.endInclusive)
                        .layout(width, height, density, navigationInsets.bottom).coverTop / height
                    settings.update(current.copy(coverTop = nextTop.coerceIn(
                        LockscreenGeometry.COVER_RANGE.start, topLimit.coerceAtLeast(LockscreenGeometry.COVER_RANGE.start),
                    )))
                },
            )
        }
        if (layout.infoWidth > 0) {
            EditorTarget(
                Element.Info, selected, frame(width, layout.infoWidth, infoY, infoHeight),
                { selected = Element.Info },
                { delta ->
                    val current = settings.geometry.value
                    val nextBottom = (layout.infoBottom - delta) / height
                    settings.update(current.copy(infoBottom = nextBottom.coerceIn(LockscreenGeometry.INFO_RANGE)))
                },
            ) {
                AndroidView(
                    factory = { PlaybackInfo(it, canControl = { false }, onOutsideInteraction = {}).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    } },
                    modifier = Modifier.matchParentSize(),
                    update = {
                        it.resize(geometry)
                        it.bind(previewTrack)
                        it.setPlaybackVisible(true)
                    },
                )
            }
        }
        if (controlsY != null) {
            EditorTarget(
                Element.Controls, selected, frame(width, layout.controlsWidth, controlsY, layout.controlsHeight),
                { selected = Element.Controls },
                { delta ->
                    val current = settings.geometry.value
                    val bottom = checkNotNull(layout.controlsBottom) - delta
                    val offset = (bottom - current.controlsBaseInset(height, density)) / density
                    settings.update(current.copy(controlsOffsetDp = offset.coerceIn(LockscreenGeometry.CONTROLS_RANGE)))
                },
            ) {
                AndroidView(
                    factory = { PlaybackControls(it, canControl = { false }).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    } },
                    modifier = Modifier.matchParentSize(),
                    update = {
                        it.resize(geometry)
                        it.bind(previewTrack.isPlaying)
                    },
                )
            }
        }

        val placement = when (selected) {
            Element.Cover -> coverY
            Element.Info -> infoY
            Element.Controls -> controlsY
        }
        Box(
            Modifier.align(if (hudAtTop) Alignment.TopCenter else Alignment.BottomCenter)
                .windowInsetsPadding(ComposeInsets.displayCutout)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp + with(LocalDensity.current) {
                    if (hudAtTop) 0.dp else navigationInsets.bottom.toDp()
                }),
        ) {
            EditorHud(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(max = hudMaxHeight),
                selected = selected,
                geometry = geometry,
                layout = layout,
                topPx = placement,
                expanded = hudExpanded,
                atTop = hudAtTop,
                onExpand = { hudExpanded = !hudExpanded },
                onMove = { hudAtTop = !hudAtTop },
                update = settings::update,
                hasReference = screenshot != null,
                referenceStatus = when {
                    referenceSave == WallpaperSave.Saving -> R.string.editor_reference_saving
                    referenceSave == WallpaperSave.Failed -> R.string.editor_reference_error
                    decodedReference?.isFailure == true -> R.string.editor_reference_error
                    reference != null && decodedReference == null -> R.string.editor_reference_loading
                    else -> null
                },
                opacity = opacity,
                setOpacity = { opacity = it },
                saveOpacity = { settings.saveReferenceOpacity(opacity) },
                pickReference = pickReference,
                done = done,
            )
        }
    }
}

@Composable
private fun frame(viewportWidth: Int, width: Int, top: Int, height: Int): Modifier = with(LocalDensity.current) {
    Modifier.offset { IntOffset((viewportWidth - width) / 2, top) }
        .size(width.toDp(), height.toDp())
}

@Composable
private fun EditorTarget(
    element: Element,
    selected: Element,
    modifier: Modifier,
    select: () -> Unit,
    drag: (Float) -> Unit,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val label = stringResource(element.label)
    val currentDrag by rememberUpdatedState(drag)
    val isSelected = selected == element
    Box(modifier) {
        content()
        Box(
            Modifier.matchParentSize()
                .semantics {
                    contentDescription = label
                    this.selected = isSelected
                }
                .clickable(interactionSource = null, indication = null, onClick = select)
                .pointerInput(element) {
                    var totalY = 0f
                    var dragFromStart = currentDrag
                    detectDragGestures(onDragStart = {
                        totalY = 0f
                        dragFromStart = currentDrag
                        select()
                    }) { change, amount ->
                        change.consume()
                        totalY += amount.y
                        dragFromStart(totalY)
                    }
                },
        )
        if (isSelected) {
            val outline = Color.White.copy(alpha = 0.8f)
            Canvas(Modifier.matchParentSize()) {
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    outline,
                    topLeft = Offset(stroke, stroke),
                    size = Size((size.width - stroke * 2).coerceAtLeast(0f), (size.height - stroke * 2).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(if (element == Element.Cover) 24.dp.toPx() else 10.dp.toPx()),
                    style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                )
            }
        }
    }
}

@Composable
private fun EditorHud(
    modifier: Modifier,
    selected: Element,
    geometry: LockscreenGeometry,
    layout: LockscreenLayout,
    topPx: Int?,
    expanded: Boolean,
    atTop: Boolean,
    onExpand: () -> Unit,
    onMove: () -> Unit,
    update: (LockscreenGeometry) -> Unit,
    hasReference: Boolean,
    referenceStatus: Int?,
    opacity: Float,
    setOpacity: (Float) -> Unit,
    saveOpacity: () -> Unit,
    pickReference: () -> Unit,
    done: () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onExpand, modifier = Modifier.weight(1f)) {
                    Text(stringResource(if (expanded) R.string.editor_collapse else R.string.editor_expand))
                }
                TextButton(onClick = onMove) {
                    Text(stringResource(if (atTop) R.string.editor_move_down else R.string.editor_move_up))
                }
                TextButton(onClick = done) { Text(stringResource(R.string.editor_done)) }
            }
            if (expanded) {
                val widthPx = when (selected) {
                    Element.Cover -> layout.width
                    Element.Info -> layout.infoWidth
                    Element.Controls -> layout.controlsWidth
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(selected.label), style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (topPx == null) stringResource(R.string.editor_no_room)
                        else stringResource(R.string.editor_geometry, widthPx, topPx),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                val panelScales = LockscreenGeometry.PANEL_SCALE_RANGE
                when (selected) {
                    Element.Cover -> SizeSlider(
                        R.string.editor_cover_width, 1f - 2f * geometry.sideInset,
                        (1f - 2f * LockscreenGeometry.SIDE_RANGE.endInclusive)..(1f - 2f * LockscreenGeometry.SIDE_RANGE.start),
                    ) { update(geometry.copy(sideInset = (1f - it) / 2f)) }
                    Element.Info -> SizeSlider(R.string.editor_info_scale, geometry.infoScale, panelScales) {
                        update(geometry.copy(infoScale = it))
                    }
                    Element.Controls -> SizeSlider(R.string.editor_controls_scale, geometry.controlsScale, panelScales) {
                        update(geometry.copy(controlsScale = it))
                    }
                }
                if (hasReference) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.editor_opacity), style = MaterialTheme.typography.labelMedium)
                        Text(stringResource(R.string.geometry_percent, (opacity * 100).roundToInt()),
                            style = MaterialTheme.typography.labelMedium)
                    }
                    Slider(opacity, onValueChange = setOpacity, onValueChangeFinished = saveOpacity)
                }
                referenceStatus?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(onClick = pickReference, enabled = referenceStatus != R.string.editor_reference_saving) {
                        Text(stringResource(R.string.editor_pick_reference))
                    }
                    TextButton(onClick = { update(LockscreenGeometry()) }) { Text(stringResource(R.string.editor_reset)) }
                }
            }
        }
    }
}

@Composable
private fun SizeSlider(label: Int, scale: Float, range: ClosedFloatingPointRange<Float>, update: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        Text(stringResource(R.string.geometry_percent, (scale * 100).roundToInt()), style = MaterialTheme.typography.labelMedium)
    }
    Slider(scale, onValueChange = update, valueRange = range)
}

@Composable
private fun sampleTrack() = MediaTrackState.Active(
    packageName = "",
    title = stringResource(R.string.editor_sample_title),
    artist = stringResource(R.string.editor_sample_artist),
    artwork = null,
    colors = PaletteExtractor.fallback,
    isPlaying = false,
    trackKey = "layout-editor",
    durationMs = 192_000,
    positionMs = 72_000,
    positionUpdateTimeMs = 0,
    playbackSpeed = 0f,
)

private suspend fun decodeReference(file: File, maxEdge: Int): Result<Bitmap> = withContext(Dispatchers.IO) {
    try {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val size = info.size
            val scale = minOf(1f, maxEdge.toFloat() / maxOf(size.width, size.height))
            if (scale < 1f) decoder.setTargetSize(
                (size.width * scale).roundToInt().coerceAtLeast(1),
                (size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
        Result.success(bitmap)
    } catch (error: IOException) {
        Result.failure(error)
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    }
}
