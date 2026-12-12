package com.auralock.media

import android.content.ContentResolver
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.net.Uri
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class ArtworkImage(
    val bitmap: Bitmap,
    val width: Int,
    val height: Int,
    val source: String,
) {
    val pixels get() = width.toLong() * height
    val debugInfo get() = "${width}×${height} · $source"
}

internal sealed interface ArtworkSource {
    val label: String

    data class LocalUri(val uri: Uri, override val label: String) : ArtworkSource
    data class Embedded(val bitmap: Bitmap, override val label: String) : ArtworkSource
    data class NotificationIcon(val icon: Icon) : ArtworkSource {
        override val label = "Notification largeIcon"
    }
}

internal suspend fun List<ArtworkSource>.loadArtwork(
    context: Context,
    packageName: String,
    publish: suspend (ArtworkImage) -> Unit,
) {
    var candidates = this
    var bestPixels = 0L
    for (retryDelay in artworkRetryDelays) {
        if (retryDelay > 0) delay(retryDelay)
        val (image, pending) = candidates.loadBestArtwork(context, packageName)
        if (image != null && image.pixels >= bestPixels) {
            bestPixels = image.pixels
            publish(image)
        }
        if (pending.isEmpty()) return
        candidates = pending
    }
}

private data class ArtworkLoad(val best: ArtworkImage?, val pending: List<ArtworkSource.LocalUri>)

private suspend fun List<ArtworkSource>.loadBestArtwork(context: Context, packageName: String): ArtworkLoad =
    withContext(Dispatchers.IO) {
        var best: ArtworkImage? = null
        val pending = mutableListOf<ArtworkSource.LocalUri>()
        for (source in this@loadBestArtwork) {
            ensureActive()
            val candidate = try {
                when (source) {
                    is ArtworkSource.LocalUri -> decodeUri(context.contentResolver, source.uri, source.label)
                    is ArtworkSource.Embedded -> fromBitmap(source.bitmap, source.label)
                    is ArtworkSource.NotificationIcon -> fromIcon(context, source)
                }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: Resources.NotFoundException) {
                null
            }
            if (candidate == null && source is ArtworkSource.LocalUri) pending.add(source)
            if (candidate != null && candidate.pixels > (best?.pixels ?: 0L) &&
                !candidate.isTelegraphPlaceholder(packageName)
            ) best = candidate
        }
        ArtworkLoad(best, pending)
    }

private fun decodeUri(resolver: ContentResolver, uri: Uri, label: String): ArtworkImage {
    var width = 0
    var height = 0
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        width = info.size.width
        height = info.size.height
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = sampleScale(width, height)
        if (scale < 1f) decoder.setTargetSize(scaled(width, scale), scaled(height, scale))
    }
    return ArtworkImage(bitmap, width, height, label)
}

private fun fromBitmap(bitmap: Bitmap, label: String): ArtworkImage? {
    if (bitmap.isRecycled) return null
    val width = bitmap.width
    val height = bitmap.height
    val scale = sampleScale(width, height)
    val texture = if (scale < 1f) {
        Bitmap.createScaledBitmap(bitmap, scaled(width, scale), scaled(height, scale), true)
    } else bitmap
    return ArtworkImage(texture, width, height, label)
}

private fun fromIcon(context: Context, source: ArtworkSource.NotificationIcon): ArtworkImage? {
    val drawable = source.icon.loadDrawable(context) ?: return null
    if (drawable is BitmapDrawable) return fromBitmap(drawable.bitmap, source.label)
    val width = drawable.intrinsicWidth
    val height = drawable.intrinsicHeight
    if (width <= 0 || height <= 0) return null
    val scale = sampleScale(width, height)
    val bitmap = Bitmap.createBitmap(scaled(width, scale), scaled(height, scale), Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, bitmap.width, bitmap.height)
    drawable.draw(Canvas(bitmap))
    return ArtworkImage(bitmap, width, height, source.label)
}

internal fun Icon.toArtworkSource(): ArtworkSource? {
    if (type != Icon.TYPE_URI && type != Icon.TYPE_URI_ADAPTIVE_BITMAP) {
        return ArtworkSource.NotificationIcon(this)
    }
    val iconUri = uri
    val path = iconUri.path
    val localUri = if (iconUri.scheme == null && path?.startsWith('/') == true) {
        Uri.fromFile(File(path))
    } else iconUri
    return localUri.takeIf(Uri::isLocalArtwork)?.let { ArtworkSource.LocalUri(it, "Notification largeIcon") }
}

internal fun MediaMetadata.artworkSources(): List<ArtworkSource> = buildList {
    for ((key, label) in uriKeys) {
        val uri = getString(key)?.let(Uri::parse) ?: continue
        if (uri.isLocalArtwork()) add(ArtworkSource.LocalUri(uri, label))
    }
    for ((key, label) in bitmapKeys) {
        getBitmap(key)?.takeUnless(Bitmap::isRecycled)?.let { add(ArtworkSource.Embedded(it, label)) }
    }
}

private fun Uri.isLocalArtwork() =
    scheme == ContentResolver.SCHEME_CONTENT || scheme == ContentResolver.SCHEME_FILE

private fun sampleScale(width: Int, height: Int) = minOf(1f, 2048f / maxOf(width, height))

private fun scaled(value: Int, scale: Float) = (value * scale).roundToInt().coerceAtLeast(1)

private fun ArtworkImage.isTelegraphPlaceholder(packageName: String): Boolean {
    if (packageName != "ir.ilmili.telegraph" || source != "Notification largeIcon" ||
        bitmap.width != bitmap.height || bitmap.width !in 24..512
    ) return false
    val pixels = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false)
        ?: return false else bitmap
    val grid = telegraphPlaceholder.size
    for ((row, pattern) in telegraphPlaceholder.withIndex()) {
        for ((column, mark) in pattern.withIndex()) {
            val shade = when (mark) {
                '.' -> 0x2d
                '#' -> 0x5a
                else -> continue // Skip points near antialiased edges.
            }
            val x = (2 * column + 1) * pixels.width / (2 * grid)
            val y = (2 * row + 1) * pixels.height / (2 * grid)
            val pixel = pixels.getPixel(x, y)
            if (abs(Color.red(pixel) - shade) > 8 || abs(Color.green(pixel) - shade) > 8 ||
                abs(Color.blue(pixel) - shade) > 8
            ) return false
        }
    }
    return true
}

// Samples of Telegraph's large notification icon for tracks without a cover, before wallpaper dimming.
private val telegraphPlaceholder = listOf(
    "............",
    "............",
    "....#####-..",
    "....###-#-..",
    "..#.#####-..",
    "..#.#--##-..",
    "..#.#..##-..",
    "..#.#####-..",
    "..#-........",
    "..-#####....",
    "............",
    "............",
)

private val artworkRetryDelays = longArrayOf(0L, 250L, 750L, 2_000L)

private val uriKeys = listOf(
    MediaMetadata.METADATA_KEY_ALBUM_ART_URI to "ALBUM_ART_URI",
    MediaMetadata.METADATA_KEY_ART_URI to "ART_URI",
    MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI to "DISPLAY_ICON_URI",
)
private val bitmapKeys = listOf(
    MediaMetadata.METADATA_KEY_ALBUM_ART to "ALBUM_ART",
    MediaMetadata.METADATA_KEY_ART to "ART",
    MediaMetadata.METADATA_KEY_DISPLAY_ICON to "DISPLAY_ICON",
)
