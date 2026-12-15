package com.auralock.media

import android.app.Notification
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.os.Parcelable
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.auralock.color.ExtractedPalette
import com.auralock.color.PaletteExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AuraNotificationListenerService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val manager by lazy { checkNotNull(getSystemService(MediaSessionManager::class.java)) }
    private val listenerComponent by lazy { ComponentName(this, javaClass) }

    private var sessions = linkedMapOf<MediaSession.Token, ObservedSession>()
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var selected: Track? = null
    private var preparedArtwork = Artwork()
    private var artworkJob: Job? = null
    private var requestedSources = emptyList<ArtworkSource>()
    private val notifications = mutableMapOf<String, MediaNotification>()
    private var trackGeneration = 0L

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (sessionsListener != null) return

        val listener = object : MediaSessionManager.OnActiveSessionsChangedListener {
            override fun onActiveSessionsChanged(controllers: MutableList<MediaController>?) {
                if (sessionsListener === this) syncSessions(controllers.orEmpty())
            }
        }
        sessionsListener = listener
        try {
            manager.addOnActiveSessionsChangedListener(listener, listenerComponent, handler)
            syncSessions(manager.getActiveSessions(listenerComponent))
        } catch (_: SecurityException) {
            disconnect()
        }
    }

    override fun onListenerDisconnected() {
        disconnect()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        disconnect()
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sessionsListener == null || sessions.values.none { it.controller.packageName == sbn.packageName }) return
        val changed = updateNotification(sbn)
        val track = selected?.takeIf { it.packageName == sbn.packageName } ?: return
        val refreshUri = notifications[sbn.key]?.let { notification ->
            notification.matches(track) && notification.sources.any { it is ArtworkSource.LocalUri }
        } == true
        if (changed || refreshUri) refreshTrack(reloadLocalArtwork = refreshUri)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val removed = notifications.remove(sbn.key)
        if (removed != null && removed.packageName == selected?.packageName) refreshTrack()
    }

    @Suppress("DEPRECATION")
    private fun updateNotification(sbn: StatusBarNotification): Boolean {
        if (sbn.user != Process.myUserHandle()) return false
        val notification = sbn.notification
        val extras = notification.extras ?: Bundle.EMPTY
        val token = extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val sources = buildList {
            notification.getLargeIcon()?.toArtworkSource()?.let(::add)
            when (val largeIcon = extras.getParcelable<Parcelable>(Notification.EXTRA_LARGE_ICON)) {
                is Bitmap -> add(ArtworkSource.Embedded(largeIcon, "Notification largeIcon"))
                is Icon -> if (largeIcon !== notification.getLargeIcon()) largeIcon.toArtworkSource()?.let(::add)
            }
        }
        if (sources.isEmpty() || (token == null && title.isBlank() && notification.category != Notification.CATEGORY_TRANSPORT)) {
            return notifications.remove(sbn.key) != null
        }
        val current = MediaNotification(sbn.packageName, token, title, sources)
        return notifications.put(sbn.key, current) != current
    }

    private fun syncSessions(controllers: List<MediaController>) {
        val previousPackages = sessions.values.mapTo(hashSetOf()) { it.controller.packageName }
        val updated = linkedMapOf<MediaSession.Token, ObservedSession>()
        for (controller in controllers.distinctBy { it.sessionToken }) {
            val token = controller.sessionToken
            updated[token] = sessions.remove(token) ?: ObservedSession(controller).also {
                controller.registerCallback(it, handler)
            }
        }
        sessions.values.forEach { it.controller.unregisterCallback(it) }
        sessions = updated
        val packages = sessions.values.mapTo(hashSetOf()) { it.controller.packageName }
        if (packages != previousPackages) {
            notifications.clear()
            if (packages.isNotEmpty()) {
                activeNotifications.orEmpty().filter { it.packageName in packages }.forEach(::updateNotification)
            }
        }
        refreshTrack()
    }

    private fun disconnect() {
        val listener = sessionsListener
        sessionsListener = null
        listener?.let { manager.removeOnActiveSessionsChangedListener(it) }
        sessions.values.forEach { it.controller.unregisterCallback(it) }
        sessions.clear()
        notifications.clear()
        clearTrack()
    }

    private fun refreshTrack(reloadLocalArtwork: Boolean = false) {
        val session = sessions.values.firstOrNull { it.playback?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.values.firstOrNull { it.playback?.state in pausedStates }
            ?: sessions.values.firstOrNull {
                it.playback?.state != PlaybackState.STATE_NONE && it.playback?.state != PlaybackState.STATE_STOPPED
            }
        if (session == null) {
            clearTrack()
            return
        }

        val previous = selected
        val metadata = session.metadata
        val sessionTrack = Track(
            token = session.controller.sessionToken,
            packageName = session.controller.packageName,
            mediaId = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty(),
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
                .ifBlank { metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty() },
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
                .ifBlank { metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty() },
            album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            sources = session.artworkSources,
            durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L,
            playback = session.playback,
        )
        val sameTrack = previous?.takeIf(sessionTrack::isSameTrackAs)
        val track = sameTrack?.let(sessionTrack::fillMissingFrom)
            ?: sessionTrack.copy(key = "${sessionTrack.packageName}:${++trackGeneration}")
        selected = track

        val sources = track.sources + notifications.values.filter { it.matches(track) }.flatMap { it.sources }
        val refreshUri = reloadLocalArtwork && artworkJob?.isActive != true &&
            sources.any { it is ArtworkSource.LocalUri }
        if (sameTrack == null || requestedSources != sources || refreshUri) {
            requestedSources = sources
            artworkJob?.cancel()
            artworkJob = null
            if (sameTrack == null) preparedArtwork = Artwork()
            if (sources.isNotEmpty()) {
                artworkJob = scope.launch {
                    sources.loadArtwork(
                        this@AuraNotificationListenerService,
                        track.packageName,
                        ::publishArtwork,
                        ::clearArtwork,
                    )
                }
            }
        }

        publishTrack()
    }

    private suspend fun publishArtwork(image: ArtworkImage) {
        val bitmap = image.bitmap
        val previous = preparedArtwork
        val oldBitmap = previous.bitmap
        val samePixels = bitmap === oldBitmap || withContext(Dispatchers.Default) {
            oldBitmap != null && bitmap.config != Bitmap.Config.HARDWARE &&
                oldBitmap.config != Bitmap.Config.HARDWARE && bitmap.sameAs(oldBitmap)
        }
        if (samePixels && image.debugInfo == previous.debugInfo) return
        val colors = if (samePixels) previous.colors else PaletteExtractor.extract(bitmap)
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            Log.d("AuraArtwork", image.debugInfo)
        }
        preparedArtwork = Artwork(if (samePixels) oldBitmap else bitmap, colors, image.debugInfo)
        publishTrack()
    }

    private fun clearArtwork() {
        if (preparedArtwork.bitmap == null && preparedArtwork.debugInfo.isEmpty()) return
        preparedArtwork = Artwork()
        publishTrack()
    }

    private fun clearTrack() {
        artworkJob?.cancel()
        artworkJob = null
        selected = null
        requestedSources = emptyList()
        preparedArtwork = Artwork()
        MediaRepository.publish(MediaTrackState.Idle, null)
    }

    private fun publishTrack() {
        val track = selected ?: return
        val playback = track.playback
        MediaRepository.publish(
            MediaTrackState.Active(
                track.packageName, track.title, track.artist, preparedArtwork.bitmap,
                preparedArtwork.colors, playback?.state == PlaybackState.STATE_PLAYING,
                track.key, track.durationMs, playback?.position?.coerceAtLeast(0L) ?: 0L,
                playback?.lastPositionUpdateTime ?: 0L, playback?.playbackSpeed ?: 0f,
                preparedArtwork.debugInfo,
            ),
            sessions[track.token]?.controller,
        )
    }

    private inner class ObservedSession(val controller: MediaController) : MediaController.Callback() {
        private val token = controller.sessionToken
        var metadata: MediaMetadata? = controller.metadata
            private set
        var artworkSources = metadata?.artworkSources().orEmpty()
            private set
        var playback: PlaybackState? = controller.playbackState
            private set

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            if (sessions[token] !== this) return
            this.metadata = metadata
            artworkSources = metadata?.artworkSources().orEmpty()
            refreshTrack(reloadLocalArtwork = selected?.token == token)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (sessions[token] !== this) return
            val previousState = playback?.state
            playback = state
            val retryArtwork = selected?.token == token &&
                state?.state != previousState &&
                state?.state == PlaybackState.STATE_PLAYING &&
                preparedArtwork.bitmap == null
            refreshTrack(reloadLocalArtwork = retryArtwork)
        }

        override fun onSessionDestroyed() {
            if (sessions[token] !== this) return
            sessions.remove(token)
            controller.unregisterCallback(this)
            if (sessions.values.none { it.controller.packageName == controller.packageName }) {
                notifications.values.removeAll { it.packageName == controller.packageName }
            }
            refreshTrack()
        }
    }

    private data class Track(
        val token: MediaSession.Token,
        val packageName: String,
        val mediaId: String,
        val title: String,
        val artist: String,
        val album: String,
        val sources: List<ArtworkSource>,
        val durationMs: Long,
        val playback: PlaybackState?,
        val key: String = "",
    ) {
        fun isSameTrackAs(previous: Track): Boolean = isSameTrackMetadata(
            sameToken = token == previous.token,
            mediaId = mediaId,
            previousMediaId = previous.mediaId,
            title = title,
            previousTitle = previous.title,
            artist = artist,
            previousArtist = previous.artist,
            album = album,
            previousAlbum = previous.album,
        )

        fun fillMissingFrom(previous: Track): Track = copy(
            mediaId = mediaId.ifBlank { previous.mediaId },
            title = title.ifBlank { previous.title },
            artist = artist.ifBlank { previous.artist },
            album = album.ifBlank { previous.album },
            sources = sources.ifEmpty { previous.sources },
            durationMs = durationMs.takeIf { it > 0 } ?: previous.durationMs,
            key = previous.key,
        )
    }

    private data class Artwork(
        val bitmap: Bitmap? = null,
        val colors: ExtractedPalette = PaletteExtractor.fallback,
        val debugInfo: String = "",
    )

    private data class MediaNotification(
        val packageName: String,
        val token: MediaSession.Token?,
        val title: String,
        val sources: List<ArtworkSource>,
    ) {
        fun matches(track: Track): Boolean = notificationMatchesTrack(
            notificationPackage = packageName,
            hasToken = token != null,
            tokenMatches = token == track.token,
            notificationTitle = title,
            trackPackage = track.packageName,
            trackTitle = track.title,
            trackArtist = track.artist,
        )
    }

    private companion object {
        val pausedStates = setOf(
            PlaybackState.STATE_PAUSED,
            PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_FAST_FORWARDING,
            PlaybackState.STATE_REWINDING,
        )
    }
}

internal fun isSameTrackMetadata(
    sameToken: Boolean,
    mediaId: String,
    previousMediaId: String,
    title: String,
    previousTitle: String,
    artist: String,
    previousArtist: String,
    album: String,
    previousAlbum: String,
): Boolean = sameToken &&
    !mediaId.conflictsWith(previousMediaId) &&
    !title.conflictsWith(previousTitle) &&
    !artist.conflictsWith(previousArtist) &&
    !album.conflictsWith(previousAlbum)

private fun String.conflictsWith(other: String): Boolean =
    isNotBlank() && other.isNotBlank() && this != other

internal fun notificationMatchesTrack(
    notificationPackage: String,
    hasToken: Boolean,
    tokenMatches: Boolean,
    notificationTitle: String,
    trackPackage: String,
    trackTitle: String,
    trackArtist: String,
): Boolean = notificationPackage == trackPackage && when {
    hasToken -> tokenMatches &&
        (notificationTitle.isBlank() || trackTitle.isBlank() || notificationTitleMatchesTrack(notificationTitle, trackTitle, trackArtist))
    notificationTitle.isNotBlank() -> trackTitle.isNotBlank() &&
        notificationTitleMatchesTrack(notificationTitle, trackTitle, trackArtist)
    else -> true // Tokenless transport notification with no title to correlate.
}

internal fun notificationTitleMatchesTrack(
    notificationTitle: String,
    trackTitle: String,
    trackArtist: String,
): Boolean {
    val notif = notificationTitle.trim()
    val title = trackTitle.trim()
    if (notif.equals(title, ignoreCase = true)) return true
    val artist = trackArtist.trim()
    if (artist.isEmpty()) return false
    return notif.equals("$artist - $title", ignoreCase = true) ||
        notif.equals("$artist — $title", ignoreCase = true) ||
        notif.equals("$title - $artist", ignoreCase = true) ||
        notif.equals("$title — $artist", ignoreCase = true)
}
