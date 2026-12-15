package com.auralock.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteContrastTest {
    @Test
    fun pureWhiteCoverMaintainsStrongContrastAcrossAllFourGradientColors() {
        val white = 0xFFFFFFFF.toInt()
        val palette = PaletteExtractor.fromSwatches(
            dominant = white,
            vibrant = white,
            darkMuted = white,
            muted = white,
            lightVibrant = white,
            lightMuted = white,
        )

        assertTrue("primary contrast >= 4.5", PaletteExtractor.contrastWithWhite(palette.primary) >= 4.5)
        assertTrue("background contrast >= 4.5", PaletteExtractor.contrastWithWhite(palette.background) >= 4.5)
        assertTrue("secondary contrast >= 3.2", PaletteExtractor.contrastWithWhite(palette.secondary) >= 3.2)
        assertTrue("accent contrast >= 2.8", PaletteExtractor.contrastWithWhite(palette.accent) >= 2.8)
    }

    @Test
    fun brightYellowAndPastelCoversStayLegibleForWhiteOverlayText() {
        val brightYellow = 0xFFFFFF00.toInt()
        val pastelPink = 0xFFFFD6E8.toInt()
        val brightCyan = 0xFF80FFFF.toInt()

        val palette = PaletteExtractor.fromSwatches(
            dominant = brightYellow,
            vibrant = brightYellow,
            darkMuted = pastelPink,
            muted = brightCyan,
            lightVibrant = 0xFFFFFFCC.toInt(),
            lightMuted = pastelPink,
        )

        assertTrue(PaletteExtractor.contrastWithWhite(palette.primary) >= 4.5)
        assertTrue(PaletteExtractor.contrastWithWhite(palette.background) >= 4.5)
        assertTrue(PaletteExtractor.contrastWithWhite(palette.secondary) >= 3.2)
        assertTrue(PaletteExtractor.contrastWithWhite(palette.accent) >= 2.8)
    }

    @Test
    fun missingDominantSwatchFallsBackToDefaultPalette() {
        val palette = PaletteExtractor.fromSwatches(null, null, null, null, null, null)
        assertEquals(PaletteExtractor.fallback, palette)
    }

    @Test
    fun identicalDarkAndPrimaryColorsSeparateBackgroundFromPrimary() {
        val darkBlue = 0xFF102040.toInt()
        val palette = PaletteExtractor.fromSwatches(
            dominant = darkBlue,
            vibrant = darkBlue,
            darkMuted = darkBlue,
            muted = null,
            lightVibrant = null,
            lightMuted = null,
        )
        assertTrue(palette.background != palette.primary)
        assertTrue(PaletteExtractor.contrastWithWhite(palette.background) >= 4.5)
    }
}
