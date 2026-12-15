package com.auralock.color

import android.graphics.Bitmap
import androidx.palette.graphics.Palette
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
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
        val copied = bitmap.config == Bitmap.Config.HARDWARE
        val softwareBitmap = when {
            bitmap.isRecycled -> null
            copied -> bitmap.copy(Bitmap.Config.ARGB_8888, false)
            else -> bitmap
        } ?: return@withContext fallback

        val palette = try {
            Palette.from(softwareBitmap).generate()
        } finally {
            if (copied) softwareBitmap.recycle()
        }
        fromSwatches(
            dominant = palette.dominantSwatch?.rgb,
            vibrant = palette.vibrantSwatch?.rgb,
            darkMuted = palette.darkMutedSwatch?.rgb,
            muted = palette.mutedSwatch?.rgb,
            lightVibrant = palette.lightVibrantSwatch?.rgb,
            lightMuted = palette.lightMutedSwatch?.rgb,
        )
    }

    internal fun fromSwatches(
        dominant: Int?,
        vibrant: Int?,
        darkMuted: Int?,
        muted: Int?,
        lightVibrant: Int?,
        lightMuted: Int?,
    ): ExtractedPalette {
        val base = dominant ?: return fallback
        val primary = forWhiteText(vibrant ?: base, maximumLightness = 0.50f, minContrast = 4.5)
        val darkColor = forWhiteText(darkMuted ?: base, maximumLightness = 0.30f, minContrast = 4.5)
        val background = if (darkColor == primary) blendWithBlack(darkColor, 0.30f) else darkColor
        val secondaryCandidate = muted?.takeIf { it != primary && it != background }
            ?: withLightness(base, 0.54f)
        val secondary = forWhiteText(secondaryCandidate, maximumLightness = 0.54f, minContrast = 3.2)
        val accentCandidate = sequenceOf(lightVibrant, lightMuted, vibrant)
            .filterNotNull()
            .firstOrNull { it != primary && it != secondary && it != background }
            ?: withLightness(base, 0.60f)
        val accent = forWhiteText(accentCandidate, maximumLightness = 0.60f, minContrast = 2.8)
        return ExtractedPalette(primary, secondary, accent, background)
    }

    internal fun contrastWithWhite(color: Int): Double = 1.05 / (relativeLuminance(color) + 0.05)

    private fun forWhiteText(color: Int, maximumLightness: Float, minContrast: Double): Int {
        val hsl = rgbToHsl(color)
        hsl[2] = hsl[2].coerceAtMost(maximumLightness)
        var result = hslToRgb(hsl)
        while (contrastWithWhite(result) < minContrast && hsl[2] > 0f) {
            hsl[2] = (hsl[2] - 0.025f).coerceAtLeast(0f)
            result = hslToRgb(hsl)
        }
        return result
    }

    private fun withLightness(color: Int, lightness: Float): Int {
        val hsl = rgbToHsl(color)
        hsl[2] = lightness.coerceIn(0f, 1f)
        return hslToRgb(hsl)
    }

    private fun blendWithBlack(color: Int, ratio: Float): Int {
        val keep = (1f - ratio).coerceIn(0f, 1f)
        val r = (((color ushr 16) and 0xFF) * keep).roundToInt()
        val g = (((color ushr 8) and 0xFF) * keep).roundToInt()
        val b = ((color and 0xFF) * keep).roundToInt()
        return packRgb(r, g, b)
    }

    private fun relativeLuminance(color: Int): Double {
        val r = linearize(((color ushr 16) and 0xFF) / 255.0)
        val g = linearize(((color ushr 8) and 0xFF) / 255.0)
        val b = linearize((color and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun linearize(channel: Double): Double =
        if (channel < 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

    private fun rgbToHsl(color: Int): FloatArray {
        val rf = ((color ushr 16) and 0xFF) / 255f
        val gf = ((color ushr 8) and 0xFF) / 255f
        val bf = (color and 0xFF) / 255f
        val max = maxOf(rf, gf, bf)
        val min = minOf(rf, gf, bf)
        val delta = max - min
        val l = (max + min) * 0.5f
        var h = 0f
        var s = 0f
        if (delta != 0f) {
            s = delta / (1f - abs(2f * l - 1f))
            h = when (max) {
                rf -> ((gf - bf) / delta) % 6f
                gf -> (bf - rf) / delta + 2f
                else -> (rf - gf) / delta + 4f
            } * 60f
            if (h < 0f) h += 360f
        }
        return floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    private fun hslToRgb(hsl: FloatArray): Int {
        val h = ((hsl[0] % 360f) + 360f) % 360f
        val s = hsl[1].coerceIn(0f, 1f)
        val l = hsl[2].coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val m = l - 0.5f * c
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val (r1, g1, b1) = when ((h / 60f).toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return packRgb(
            ((r1 + m) * 255f).roundToInt(),
            ((g1 + m) * 255f).roundToInt(),
            ((b1 + m) * 255f).roundToInt(),
        )
    }

    private fun packRgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
