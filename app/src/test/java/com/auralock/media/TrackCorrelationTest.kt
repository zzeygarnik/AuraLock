package com.auralock.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackCorrelationTest {
    @Test
    fun rejectsStaleNotificationFromPreviousTrackEvenWithSameSessionToken() {
        assertFalse(
            notificationMatchesTrack(
                notificationPackage = "ir.ilmili.telegraph",
                hasToken = true,
                tokenMatches = true,
                notificationTitle = "Old Track",
                trackPackage = "ir.ilmili.telegraph",
                trackTitle = "New Undownloaded Track",
                trackArtist = "Artist",
            ),
        )
    }

    @Test
    fun matchesNotificationWithSameTokenAndMatchingOrCombinedTitle() {
        assertTrue(
            notificationMatchesTrack(
                notificationPackage = "ir.ilmili.telegraph",
                hasToken = true,
                tokenMatches = true,
                notificationTitle = "  new track ",
                trackPackage = "ir.ilmili.telegraph",
                trackTitle = "New Track",
                trackArtist = "Artist",
            ),
        )
        assertTrue(
            notificationMatchesTrack(
                notificationPackage = "com.example.player",
                hasToken = true,
                tokenMatches = true,
                notificationTitle = "Artist — New Track",
                trackPackage = "com.example.player",
                trackTitle = "New Track",
                trackArtist = "Artist",
            ),
        )
    }

    @Test
    fun tokenlessNotificationRequiresNonBlankMatchingTrackTitle() {
        assertFalse(
            notificationMatchesTrack(
                notificationPackage = "org.telegram.messenger",
                hasToken = false,
                tokenMatches = false,
                notificationTitle = "Chat Contact",
                trackPackage = "org.telegram.messenger",
                trackTitle = "",
                trackArtist = "",
            ),
        )
        assertTrue(
            notificationMatchesTrack(
                notificationPackage = "org.telegram.messenger",
                hasToken = false,
                tokenMatches = false,
                notificationTitle = "Song Name",
                trackPackage = "org.telegram.messenger",
                trackTitle = "Song Name",
                trackArtist = "Artist",
            ),
        )
    }

    @Test
    fun sameTrackMetadataPreservesPartialPauseUpdateButDetectsTrackChange() {
        assertTrue(
            isSameTrackMetadata(
                sameToken = true,
                mediaId = "",
                previousMediaId = "id-1",
                title = "Song 1",
                previousTitle = "Song 1",
                artist = "",
                previousArtist = "Artist 1",
                album = "",
                previousAlbum = "Album 1",
            ),
        )
        assertFalse(
            isSameTrackMetadata(
                sameToken = true,
                mediaId = "",
                previousMediaId = "",
                title = "Song 2",
                previousTitle = "Song 1",
                artist = "Artist 1",
                previousArtist = "Artist 1",
                album = "",
                previousAlbum = "",
            ),
        )
    }
}
