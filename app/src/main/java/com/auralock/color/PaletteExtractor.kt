package com.auralock.color

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PaletteExtractor {
    val fallback = ExtractedPalette(
        primary = 0xFF515996.toInt(),
        secondary = 0xFF777FB4.toInt(),
        accent = 0xFFD8B6EC.toInt(),
        background = 0xFF1E233D.toInt(),
    )

    suspend fun extract(bitmap: Bitmap): ExtractedPalette = withContext(Dispatchers.Default) {
        val softwareBitmap = when {
            bitmap.isRecycled -> null
            bitmap.config == Bitmap.Config.HARDWARE -> bitmap.copy(Bitmap.Config.ARGB_8888, false)
            else -> bitmap
        } ?: return@withContext fallback

        val palette = Palette.from(softwareBitmap).generate()
        val base = palette.dominantSwatch?.rgb ?: return@withContext fallback
        val primary = forWhiteText(palette.vibrantSwatch?.rgb ?: base, 0.50f)
        val darkColor = forWhiteText(palette.darkMutedSwatch?.rgb ?: base, 0.30f)
        val background = if (darkColor == primary) ColorUtils.blendARGB(darkColor, Color.BLACK, 0.30f)
        else darkColor
        val secondary = palette.mutedSwatch?.rgb?.takeIf { it != primary && it != background }
            ?: withLightness(base, 0.62f)
        val accent = sequenceOf(palette.lightVibrantSwatch, palette.lightMutedSwatch, palette.vibrantSwatch)
            .filterNotNull()
            .map { it.rgb }
            .firstOrNull { it != primary && it != secondary && it != background }
            ?: withLightness(base, 0.79f)

        ExtractedPalette(primary, secondary, accent, background)
    }

    private fun forWhiteText(color: Int, maximumLightness: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[2] = hsl[2].coerceAtMost(maximumLightness)
        var result = ColorUtils.HSLToColor(hsl)
        while (ColorUtils.calculateContrast(Color.WHITE, result) < 4.5) {
            hsl[2] = (hsl[2] - 0.025f).coerceAtLeast(0f)
            result = ColorUtils.HSLToColor(hsl)
        }
        return result
    }

    private fun withLightness(color: Int, lightness: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[2] = lightness
        return ColorUtils.HSLToColor(hsl)
    }
}
