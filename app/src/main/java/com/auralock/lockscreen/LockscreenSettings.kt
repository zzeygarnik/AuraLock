package com.auralock.lockscreen

import android.content.Context
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LockscreenGeometry(
    val sideInset: Float = 0.125f,
    val coverTop: Float = 0.23f,
    val infoBottom: Float = 0.33f,
    val controlsOffsetDp: Float = 0f,
    val infoScale: Float = 1f,
    val controlsScale: Float = 1f,
) {
    fun layout(width: Int, height: Int, density: Float, gestureInset: Int = 0): LockscreenLayout {
        // The calibrated Pixel scan target is centered near 73% of the portrait display height.
        val infoInset = ceil(height * infoBottom.coerceIn(INFO_RANGE)).toInt()
        val coverMinTop = height * COVER_RANGE.start
        val infoHeight = infoHeightPx(density, showProgress = true)
        val coverBottomLimit = height - infoInset - infoHeight - 12 * density
        val side = minOf(width * (1f - 2f * sideInset), coverBottomLimit - coverMinTop)
            .coerceAtLeast(0f).toInt()
        val top = minOf(height * coverTop, coverBottomLimit - side).coerceAtLeast(0f)
        val controlsHeight = controlsSizePx(CONTROLS_HEIGHT_DP, density)
        val controlsWidth = controlsHeight * 3 + controlsSizePx(CONTROLS_SPACING_DP, density) * 2
        val minimumControlsInset = maxOf(ceil(height * LOWER_HINT_ZONE).toInt(), gestureInset + ceil(8 * density).toInt())
        val maximumControlsInset = height - ceil(height * SCAN_ZONE_END).toInt() - controlsHeight
        val controlsInset = if (minimumControlsInset <= maximumControlsInset && controlsWidth <= width) {
            (controlsBaseInset(height, density) + controlsOffsetDp * density).roundToInt()
                .coerceIn(minimumControlsInset, maximumControlsInset)
        } else null
        val infoWidth = (side * infoScale).roundToInt().coerceIn(0, width)
        return LockscreenLayout(side, top, infoWidth, infoInset, controlsWidth, controlsHeight, controlsInset)
    }

    fun infoSizePx(dp: Int, density: Float) = (dp * density * infoScale).roundToInt()

    fun infoHeightPx(density: Float, showProgress: Boolean) =
        infoSizePx(INFO_TITLE_HEIGHT_DP, density) + infoSizePx(INFO_ARTIST_HEIGHT_DP, density) +
            if (showProgress) infoSizePx(PROGRESS_HEIGHT_DP, density) else 0

    fun controlsSizePx(dp: Int, density: Float) = (dp * density * controlsScale).roundToInt()

    fun controlsBaseInset(height: Int, density: Float) =
        (height * (1f - SCAN_RING_END) - controlsSizePx(CONTROLS_HEIGHT_DP, density)) / 2f

    companion object {
        const val INFO_TITLE_HEIGHT_DP = 28
        const val INFO_ARTIST_HEIGHT_DP = 22
        const val PROGRESS_HEIGHT_DP = 42
        const val CONTROLS_HEIGHT_DP = 64
        const val CONTROLS_SPACING_DP = 36
        private const val SCAN_RING_END = 0.775f
        private const val SCAN_ZONE_END = 0.80f
        private const val LOWER_HINT_ZONE = 0.075f
        val SIDE_RANGE = 0.08f..0.25f
        val COVER_RANGE = 0.21f..0.42f
        val INFO_RANGE = 0.32f..0.45f
        val CONTROLS_RANGE = -8f..48f
        val PANEL_SCALE_RANGE = 0.8f..1.15f
    }
}

data class LockscreenLayout(
    val width: Int,
    val coverTop: Float,
    val infoWidth: Int,
    val infoBottom: Int,
    val controlsWidth: Int,
    val controlsHeight: Int,
    val controlsBottom: Int?,
)

class LockscreenSettings(context: Context) {
    private val preferences = context.getSharedPreferences("lockscreen_geometry", Context.MODE_PRIVATE)
    private val defaults = LockscreenGeometry()
    private val mutableGeometry = MutableStateFlow(
        LockscreenGeometry(
            preferences.getFloat("side", defaults.sideInset).coerceIn(LockscreenGeometry.SIDE_RANGE),
            preferences.getFloat("cover_top", defaults.coverTop).coerceIn(LockscreenGeometry.COVER_RANGE),
            preferences.getFloat("info_bottom", preferences.getFloat("player_bottom", defaults.infoBottom))
                .coerceIn(LockscreenGeometry.INFO_RANGE),
            preferences.getFloat("controls_offset_dp", defaults.controlsOffsetDp).coerceIn(LockscreenGeometry.CONTROLS_RANGE),
            preferences.getFloat("info_scale", defaults.infoScale).coerceIn(LockscreenGeometry.PANEL_SCALE_RANGE),
            preferences.getFloat("controls_scale", defaults.controlsScale).coerceIn(LockscreenGeometry.PANEL_SCALE_RANGE),
        ),
    )
    val geometry = mutableGeometry.asStateFlow()

    fun update(value: LockscreenGeometry) {
        if (value == mutableGeometry.value) return
        mutableGeometry.value = value
        preferences.edit().putFloat("side", value.sideInset)
            .putFloat("cover_top", value.coverTop)
            .putFloat("info_bottom", value.infoBottom)
            .putFloat("controls_offset_dp", value.controlsOffsetDp)
            .putFloat("info_scale", value.infoScale)
            .putFloat("controls_scale", value.controlsScale).apply()
    }

    val referenceOpacity get() = preferences.getFloat("reference_opacity", 0.45f).coerceIn(0f, 1f)

    fun saveReferenceOpacity(value: Float) {
        preferences.edit().putFloat("reference_opacity", value.coerceIn(0f, 1f)).apply()
    }
}
