package com.auralock.lockscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockscreenGeometryTest {
    @Test
    fun pixel11DefaultLayoutKeepsCoverInfoAndControlsNonOverlapping() {
        val geometry = LockscreenGeometry()
        val density = 2.225f // 356 dpi override from DEVLOG
        val width = 1080
        val height = 2424
        val gestureInset = 54

        val layout = geometry.layout(width, height, density, gestureInset)
        val infoHeight = geometry.infoHeightPx(density, showProgress = true)
        val infoTop = height - layout.infoBottom - infoHeight
        val coverBottom = layout.coverTop + layout.width

        assertTrue("Cover should stay at least 12dp above info block", coverBottom <= infoTop - 12f * density + 1f)
        assertNotNull("Controls should fit below fingerprint ring on Pixel 11", layout.controlsBottom)

        val controlsTop = height - layout.controlsBottom!! - layout.controlsHeight
        val scanZoneEndY = height * 0.80f
        assertTrue("Controls should stay below scan safety zone", controlsTop >= scanZoneEndY - 1f)
        assertTrue("Controls should stay above lower hint zone", layout.controlsBottom!! >= height * 0.075f)
        assertTrue("Info width should be within screen bounds", layout.infoWidth in 1..width)
    }

    @Test
    fun returnsNullControlsBottomWhenVerticalSafeZoneIsTooTight() {
        val geometry = LockscreenGeometry(controlsScale = 1.15f)
        val layout = geometry.layout(width = 1080, height = 600, density = 3f, gestureInset = 90)
        assertNull(layout.controlsBottom)
    }

    @Test
    fun returnsNullControlsBottomWhenControlsAreWiderThanScreen() {
        val geometry = LockscreenGeometry(controlsScale = 1.15f)
        val layout = geometry.layout(width = 300, height = 2400, density = 3f, gestureInset = 0)
        assertNull(layout.controlsBottom)
    }

    @Test
    fun extremeSliderBoundsNeverProduceNegativeDimensions() {
        val extremes = listOf(
            LockscreenGeometry(
                sideInset = LockscreenGeometry.SIDE_RANGE.start,
                coverTop = LockscreenGeometry.COVER_RANGE.start,
                infoBottom = LockscreenGeometry.INFO_RANGE.start,
                controlsOffsetDp = LockscreenGeometry.CONTROLS_RANGE.start,
                infoScale = LockscreenGeometry.PANEL_SCALE_RANGE.start,
                controlsScale = LockscreenGeometry.PANEL_SCALE_RANGE.start,
            ),
            LockscreenGeometry(
                sideInset = LockscreenGeometry.SIDE_RANGE.endInclusive,
                coverTop = LockscreenGeometry.COVER_RANGE.endInclusive,
                infoBottom = LockscreenGeometry.INFO_RANGE.endInclusive,
                controlsOffsetDp = LockscreenGeometry.CONTROLS_RANGE.endInclusive,
                infoScale = LockscreenGeometry.PANEL_SCALE_RANGE.endInclusive,
                controlsScale = LockscreenGeometry.PANEL_SCALE_RANGE.endInclusive,
            ),
        )
        for (geometry in extremes) {
            val layout = geometry.layout(width = 1080, height = 2424, density = 2.625f, gestureInset = 64)
            assertTrue(layout.width >= 0)
            assertTrue(layout.coverTop >= 0f)
            assertTrue(layout.infoWidth in 0..1080)
            assertEquals(geometry.controlsSizePx(LockscreenGeometry.CONTROLS_HEIGHT_DP, 2.625f), layout.controlsHeight)
        }
    }
}
