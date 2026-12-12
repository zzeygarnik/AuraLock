package com.auralock.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.auralock.color.ExtractedPalette
import com.auralock.color.PaletteExtractor
import com.auralock.lockscreen.LockscreenGeometry
import com.auralock.media.MediaTrackState
import kotlin.math.roundToInt

internal sealed interface WallpaperScene {
    data class Cover(val artwork: Bitmap, val palette: ExtractedPalette) : WallpaperScene
    data class Photo(val bitmap: Bitmap) : WallpaperScene
    data object Idle : WallpaperScene
    data class Placeholder(val palette: ExtractedPalette, val noteColor: Int) : WallpaperScene {
        companion object {
            fun from(context: Context) = Placeholder(
                palette = ExtractedPalette(
                    primary = context.getColor(android.R.color.system_neutral2_800),
                    secondary = context.getColor(android.R.color.system_neutral2_700),
                    accent = context.getColor(android.R.color.system_accent2_700),
                    background = context.getColor(android.R.color.system_neutral1_900),
                ),
                noteColor = context.getColor(android.R.color.system_accent2_100),
            )
        }
    }
}

internal fun MediaTrackState.Active.wallpaperScene(placeholder: WallpaperScene.Placeholder): WallpaperScene =
    artwork?.let { WallpaperScene.Cover(it, colors) } ?: placeholder

internal class WallpaperRenderer {
    private var currentLayer: Layer? = null
    private var incomingLayer: Layer? = null

    fun clear() {
        currentLayer = null
        incomingLayer = null
    }

    fun prepare(
        current: WallpaperScene, incoming: WallpaperScene?, width: Int, height: Int,
        density: Float, geometry: LockscreenGeometry,
    ) {
        val viewport = Viewport(width, height, density, geometry)
        val oldCurrent = currentLayer
        val oldIncoming = incomingLayer
        fun layer(scene: WallpaperScene): Layer {
            return oldCurrent?.takeIf { it.scene == scene && it.viewport == viewport }
                ?: oldIncoming?.takeIf { it.scene == scene && it.viewport == viewport }
                ?: Layer(scene, viewport)
        }
        currentLayer = layer(current)
        incomingLayer = incoming?.let(::layer)
    }

    fun finishTransition() {
        currentLayer = incomingLayer ?: currentLayer
        incomingLayer = null
    }

    fun draw(canvas: Canvas, opacity: Float) {
        currentLayer?.draw(canvas)
        val next = incomingLayer
        if (next != null && opacity > 0f) {
            val saved = canvas.saveLayerAlpha(null, (opacity * 255).roundToInt())
            next.draw(canvas)
            canvas.restoreToCount(saved)
        }
    }

    private class Layer(val scene: WallpaperScene, val viewport: Viewport) {
        private val bounds = RectF(0f, 0f, viewport.width.toFloat(), viewport.height.toFloat())
        private val background: Paint
        private val artwork: Paint?
        private val artworkBounds: RectF
        private val shadow: Paint?
        private val radius: Float

        init {
            val palette = when (scene) {
                is WallpaperScene.Cover -> scene.palette
                is WallpaperScene.Placeholder -> scene.palette
                else -> PaletteExtractor.fallback
            }
            background = if (scene is WallpaperScene.Photo) Paint().apply { color = Color.BLACK }
                else wallpaperPaint(gradient(palette, bounds.width(), bounds.height()))
            val layout = viewport.geometry.layout(viewport.width, viewport.height, viewport.density)
            val side = layout.width.toFloat()
            val left = (bounds.width() - side) * 0.5f
            artworkBounds = if (scene is WallpaperScene.Photo) bounds
                else RectF(left, layout.coverTop, left + side, layout.coverTop + side)
            radius = if (scene is WallpaperScene.Photo) 0f else 24f * viewport.density
            artwork = when (scene) {
                is WallpaperScene.Photo -> wallpaperPaint(cropShader(scene.bitmap, bounds))
                is WallpaperScene.Cover -> scene.artwork.takeIf { side > 0f }
                    ?.let { wallpaperPaint(cropShader(it, artworkBounds)) }
                is WallpaperScene.Placeholder -> if (side > 0f) {
                    wallpaperPaint(LinearGradient(
                        artworkBounds.left, artworkBounds.top, artworkBounds.right, artworkBounds.bottom,
                        palette.secondary, palette.primary, Shader.TileMode.CLAMP,
                    ))
                } else null
                WallpaperScene.Idle -> null
            }
            shadow = if (artwork != null && scene !is WallpaperScene.Photo) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    setShadowLayer(10f * viewport.density, 0f, 4f * viewport.density, 0x66000000)
                }
            } else null
        }
        private val emblem = (scene as? WallpaperScene.Placeholder)?.takeIf { artwork != null }?.let {
            MusicEmblem(artworkBounds, it.noteColor)
        }

        private class MusicEmblem(private val bounds: RectF, color: Int) {
            private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = ColorUtils.setAlphaComponent(color, 32) }
            private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            private val note = Path().apply {
                moveTo(10f, 16f)
                lineTo(10f, 5f)
                quadTo(10f, 4f, 11f, 3.75f)
                lineTo(18f, 2f)
                quadTo(19f, 1.75f, 19f, 3f)
                lineTo(19f, 6.25f)
                lineTo(12.5f, 7.9f)
                lineTo(12.5f, 17.5f)
                cubicTo(12.5f, 20.25f, 10.1f, 22f, 7.1f, 22f)
                cubicTo(4.4f, 22f, 3f, 20.75f, 3f, 18.9f)
                cubicTo(3f, 16.7f, 5.3f, 15.2f, 7.8f, 15.2f)
                quadTo(9f, 15.2f, 10f, 16f)
                close()
                val scale = bounds.width() * 0.19f / 24f
                transform(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(bounds.centerX() - 11f * scale, bounds.centerY() - 12f * scale)
                })
            }

            fun draw(canvas: Canvas) {
                canvas.drawCircle(bounds.centerX(), bounds.centerY(), bounds.width() * 0.23f, disc)
                canvas.drawPath(note, ink)
            }
        }

        fun draw(canvas: Canvas) {
            canvas.drawRect(bounds, background)
            shadow?.let { canvas.drawRoundRect(artworkBounds, radius, radius, it) }
            artwork?.let { canvas.drawRoundRect(artworkBounds, radius, radius, it) }
            emblem?.draw(canvas)
        }

        private fun wallpaperPaint(fill: Shader) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = fill
        }

        private fun cropShader(bitmap: Bitmap, destination: RectF): BitmapShader {
            val scale = maxOf(destination.width() / bitmap.width, destination.height() / bitmap.height)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(
                    destination.centerX() - bitmap.width * scale * 0.5f,
                    destination.centerY() - bitmap.height * scale * 0.5f,
                )
            }
            return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(matrix)
                setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            }
        }
    }

    private data class Viewport(val width: Int, val height: Int, val density: Float, val geometry: LockscreenGeometry)

    private companion object {
        fun gradient(palette: ExtractedPalette, width: Float, height: Float) = RuntimeShader(GRADIENT).apply {
            setFloatUniform("size", width, height)
            setColorUniform("backgroundColor", palette.background)
            setColorUniform("primaryColor", palette.primary)
            setColorUniform("secondaryColor", palette.secondary)
            setColorUniform("accentColor", palette.accent)
        }

        const val GRADIENT = """
            uniform float2 size;
            layout(color) uniform half4 backgroundColor;
            layout(color) uniform half4 primaryColor;
            layout(color) uniform half4 secondaryColor;
            layout(color) uniform half4 accentColor;

            float glow(float2 p, float2 center, float2 radius) {
                float2 d = (p - center) / radius;
                return exp(-dot(d, d));
            }

            half4 main(float2 pixel) {
                float2 p = pixel / size;
                float shade = smoothstep(0.04, 0.32, p.y);
                half3 rgb = backgroundColor.rgb;
                rgb = mix(rgb, primaryColor.rgb, half(0.86 * glow(p, float2(0.23, 0.52), float2(0.74, 0.41))));
                rgb = mix(rgb, secondaryColor.rgb, half(0.34 * glow(p, float2(0.96, 0.53), float2(0.60, 0.42))));
                rgb = mix(rgb, accentColor.rgb, half(0.17 * glow(p, float2(0.65, 0.72), float2(0.68, 0.29))));
                float lowerVignette = 0.23 * smoothstep(0.42, 0.92, p.y);
                rgb *= half(mix(0.56, 1.0, shade) * (1.0 - lowerVignette));
                float2 cell = fract(floor(pixel) * float2(0.06711056, 0.00583715));
                float noise = fract(52.9829189 * fract(cell.x + cell.y)) - 0.5;
                return half4(clamp(rgb + half(noise / 255.0), half3(0.0), half3(1.0)), 1.0);
            }
        """
    }
}
