package com.auralock.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTimingTest {
    @Test
    fun formatsMinutesAndHoursProperly() {
        assertEquals("0:00", formatTrackTime(-500L))
        assertEquals("0:00", formatTrackTime(0L))
        assertEquals("0:00", formatTrackTime(999L))
        assertEquals("0:01", formatTrackTime(1_000L))
        assertEquals("1:05", formatTrackTime(65_000L))
        assertEquals("59:59", formatTrackTime(3_599_000L))
        assertEquals("1:00:00", formatTrackTime(3_600_000L))
        assertEquals("2:05:04", formatTrackTime(7_504_000L))
        assertEquals("10:01:01", formatTrackTime(36_061_000L))
    }

    @Test
    fun widensTimeColumnsForLongTracks() {
        assertEquals(50 to 54, timeLabelWidthsDp(180_000L))
        assertEquals(58 to 64, timeLabelWidthsDp(3_600_000L))
        assertEquals(66 to 72, timeLabelWidthsDp(40_000_000L))
    }

    @Test
    fun predictsPositionAcrossPlayPauseSpeedAndClamping() {
        assertEquals(
            15_000L,
            predictTrackPositionMs(
                positionMs = 10_000L,
                positionUpdateTimeMs = 1_000L,
                playbackSpeed = 1f,
                isPlaying = true,
                durationMs = 60_000L,
                nowElapsedRealtimeMs = 6_000L,
            ),
        )
        assertEquals(
            20_000L,
            predictTrackPositionMs(
                positionMs = 10_000L,
                positionUpdateTimeMs = 1_000L,
                playbackSpeed = 2f,
                isPlaying = true,
                durationMs = 60_000L,
                nowElapsedRealtimeMs = 6_000L,
            ),
        )
        assertEquals(
            10_000L,
            predictTrackPositionMs(
                positionMs = 10_000L,
                positionUpdateTimeMs = 1_000L,
                playbackSpeed = 1f,
                isPlaying = false,
                durationMs = 60_000L,
                nowElapsedRealtimeMs = 6_000L,
            ),
        )
        assertEquals(
            60_000L,
            predictTrackPositionMs(
                positionMs = 55_000L,
                positionUpdateTimeMs = 1_000L,
                playbackSpeed = 1f,
                isPlaying = true,
                durationMs = 60_000L,
                nowElapsedRealtimeMs = 20_000L,
            ),
        )
        assertEquals(
            10_000L,
            predictTrackPositionMs(
                positionMs = 10_000L,
                positionUpdateTimeMs = 1_000L,
                playbackSpeed = Float.NaN,
                isPlaying = true,
                durationMs = 60_000L,
                nowElapsedRealtimeMs = 6_000L,
            ),
        )
    }

    @Test
    fun alignsTimerDelayToNextWholeSecond() {
        assertEquals(816L, nextSecondDelayMs(positionMs = 10_200L, playbackSpeed = 1f, durationMs = 60_000L))
        assertEquals(1_016L, nextSecondDelayMs(positionMs = 10_000L, playbackSpeed = 1f, durationMs = 60_000L))
        assertEquals(516L, nextSecondDelayMs(positionMs = 10_000L, playbackSpeed = 2f, durationMs = 60_000L))
        assertEquals(1_000L, nextSecondDelayMs(positionMs = 60_000L, playbackSpeed = 1f, durationMs = 60_000L))
        assertEquals(1_000L, nextSecondDelayMs(positionMs = 10_000L, playbackSpeed = 0f, durationMs = 60_000L))
    }

    @Test
    fun pendingSeekHoldsUntilPlayerUpdatesOrTimeout() {
        val pending = PendingSeek(
            trackKey = "pkg:1",
            targetPositionMs = 45_000L,
            basePositionMs = 10_000L,
            baseUpdateTimeMs = 5_000L,
            expiresAtMs = 5_900L,
        )

        // Still active before timeout when player hasn't updated yet.
        assertTrue(pending.isActiveFor("pkg:1", 10_000L, 5_000L, nowMs = 5_200L))
        // Clears immediately when player sends a new position or update timestamp.
        assertFalse(pending.isActiveFor("pkg:1", 45_020L, 5_200L, nowMs = 5_250L))
        assertFalse(pending.isActiveFor("pkg:1", 10_000L, 5_200L, nowMs = 5_250L))
        // Clears on track switch.
        assertFalse(pending.isActiveFor("pkg:2", 10_000L, 5_000L, nowMs = 5_200L))
        // Clears after timeout if player ignored seek.
        assertFalse(pending.isActiveFor("pkg:1", 10_000L, 5_000L, nowMs = 5_900L))
    }
}
