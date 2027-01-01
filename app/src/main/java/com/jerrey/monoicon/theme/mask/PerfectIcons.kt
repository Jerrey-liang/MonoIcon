package com.jerrey.monoicon.theme.mask

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import com.jerrey.monoicon.BuildConfig
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import java.io.IOException

/** One immutable APK bundle per process. No package request leaves the device. */
object PerfectIcons {
    const val UPSTREAM_COMMIT = "fdbfc004a6ec068641b5a0d83c32a63452d05e30"
    private const val TAG = "MonoIcon.Perfect"
    private const val MIB = 1024 * 1024
    private class Bundle(val assets: AssetManager, val entries: Map<String, PerfectIconEntry>)

    @Volatile private var loaded: Bundle? = null
    private val memory = object : LruCache<PerfectIconEntry, Foreground>(
        (Runtime.getRuntime().maxMemory() / 32).coerceIn(4L * MIB, 12L * MIB).toInt(),
    ) {
        override fun sizeOf(key: PerfectIconEntry, value: Foreground) = value.byteCount
    }

    private fun bundle(context: Context): Bundle = loaded ?: synchronized(this) {
        loaded ?: run {
            val module = if (context.packageName == BuildConfig.APPLICATION_ID) context
                else context.createPackageContext(BuildConfig.APPLICATION_ID, 0)
            val assets = module.assets
            val catalog = assets.open("perfect-icons/packages.tsv").bufferedReader(Charsets.US_ASCII).use {
                PerfectIconStore.readCatalog(it, UPSTREAM_COMMIT)
            }
            logd(TAG) { "Opened APK catalog revision=$UPSTREAM_COMMIT packages=${catalog.size}" }
            Bundle(assets, catalog).also { loaded = it }
        }
    }

    fun isSupported(context: Context, packageName: String): Boolean {
        if (!PerfectIconStore.validPackage(packageName)) return false
        return try {
            packageName in bundle(context).entries
        } catch (failure: Exception) {
            logw(TAG, "Could not read bundled catalog", failure)
            false
        }
    }

    internal fun clearDecoded() = memory.evictAll()

    internal fun mask(
        context: Context, packageName: String, size: Int, eligible: () -> Boolean = { true },
    ): Bitmap? {
        if (!PerfectIconStore.validPackage(packageName)) return null
        return try {
            val bundle = bundle(context)
            val entry = bundle.entries[packageName] ?: return null
            // Only query the package manager for packages present in the catalog.
            if (!eligible()) return null
            val cached = memory.get(entry)
            val artwork = cached ?: decodeForeground(PerfectIconStore.read(entry) { path ->
                bundle.assets.open(path, AssetManager.ACCESS_STREAMING)
            }).also { memory.put(entry, it) }
            artwork.clippedMask(size).also {
                logd(TAG) { "package=$packageName source=apk cached=${cached != null} size=$size usable=${it != null}" }
            }
        } catch (failure: Exception) {
            logw(TAG, "Bundled artwork unavailable for $packageName, trying next source", failure)
            null
        }
    }

    internal class Foreground(
        private val mask: Bitmap?,
        private val artwork: PerfectIconArtwork? = null,
        private val illustration: Boolean = false,
    ) {
        // Keep empty artwork cached, allowing the next source to supply the glyph.
        val byteCount get() = mask?.byteCount ?: 1

        // The drawable supplies the final silhouette and margin. Cropping to the
        // device's adaptive mask here would permanently remove off-center strokes.
        fun clippedMask(size: Int): Bitmap? {
            if (mask == null || artwork == null) return null
            val side = size.coerceAtLeast(1)
            val scale = side * 0.75f / artwork.extent
            val left = side * 0.5f - artwork.centerX * scale
            val top = side * 0.5f - artwork.centerY * scale
            val dst = RectF(left, top, left + mask.width * scale, top + mask.height * scale)
            val result = Bitmap.createBitmap(side, side, mask.config ?: Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (illustration) {
                val frame = RectF(side * 0.125f, side * 0.125f, side * 0.875f, side * 0.875f)
                frame.intersect(dst)
                val radius = side * 0.14f
                paint.shader = BitmapShader(mask, Shader.TileMode.DECAL, Shader.TileMode.DECAL).apply {
                    setLocalMatrix(Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(left, top)
                    })
                }
                canvas.drawRoundRect(frame, radius, radius, paint)
            } else {
                if (artwork.hairlines) {
                    // Very thin strokes otherwise fall between samples at 48 px.
                    // Keep them centered and leave normal text and logos alone.
                    val delta = side * 0.006f
                    val stroke = RectF()
                    for (dx in -1..1 step 2) for (dy in -1..1 step 2) {
                        stroke.set(dst)
                        stroke.offset(dx * delta, dy * delta)
                        canvas.drawBitmap(mask, null, stroke, paint)
                    }
                }
                canvas.drawBitmap(mask, null, dst, paint)
            }
            return result
        }
    }

    /** A complete foreground is independent of the bundled plate. */
    internal fun decodeForeground(layers: PerfectIconStore.Layers): Foreground {
        val source = decode(layers.foreground)
        val artwork = PerfectIconArtwork.measure(source.pixels, source.width, source.height)
        if (artwork != null && !artwork.fragment && !artwork.possibleOverlay) return source.foreground(artwork)

        // Some covers keep a hand, the sun, or a publisher mark on the upper
        // layer. Restore it in its original position, never as a standalone mark.
        val plate = decode(layers.background)
        if (!PerfectIconArtwork.isIllustration(plate.pixels, plate.width, plate.height)) {
            return when {
                artwork == null -> Foreground(null)
                !artwork.fragment -> source.foreground(artwork)
                else -> plate.separatedMark() ?: Foreground(null)
            }
        }
        if (artwork != null) plate.overlay(source)
        plate.insetArtwork()?.let { return it }
        val cover = PerfectIconArtwork.measure(plate.pixels, plate.width, plate.height)
            ?: return Foreground(null)
        return plate.foreground(cover, illustration = true)
    }

    private class Raster(val pixels: IntArray, val width: Int, val height: Int) {
        fun separatedMark(): Foreground? {
            val glyph = ArtworkSeparation.extract(pixels, width, height) ?: return null
            val mark = PerfectIconArtwork.measure(glyph, width, height)
                ?.takeIf { it.usableAsRecoveredMark } ?: return null
            return Raster(glyph, width, height).foreground(mark)
        }

        // A uniform frame can conceal an entire smaller cover. Trim only its
        // exterior, preserving white details inside the illustration.
        fun insetArtwork(): Foreground? {
            val corner = pixels[0]
            if (corner ushr 24 < 192) return null
            val inset = (minOf(width, height) / 16).coerceAtLeast(1)
            var left = width
            var top = height
            var right = 0
            var bottom = 0
            var content = 0
            for (y in 0 until height) for (x in 0 until width) {
                val pixel = pixels[y * width + x]
                val visible = pixel ushr 24 >= 192
                if (visible && (0..16 step 8).all { shift ->
                    kotlin.math.abs((pixel ushr shift and 255) - (corner ushr shift and 255)) <= 32
                }) continue
                if (x !in inset until width - inset || y !in inset until height - inset) return null
                if (!visible) continue
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x + 1)
                bottom = maxOf(bottom, y + 1)
                content++
            }
            val w = right - left
            val h = bottom - top
            val extent = maxOf(w, h)
            if (content == 0 || extent < maxOf(width, height) / 2 || content < extent * extent * 0.72f) {
                return separatedMark()
            }
            val cropped = IntArray(w * h)
            for (y in 0 until h) {
                val start = (top + y) * width + left
                pixels.copyInto(cropped, y * w, start, start + w)
            }
            val cover = PerfectIconArtwork.measure(cropped, w, h) ?: return null
            return Raster(cropped, w, h).foreground(cover, illustration = true)
        }

        fun overlay(source: Raster) {
            val base = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val top = Bitmap.createBitmap(source.pixels, source.width, source.height, Bitmap.Config.ARGB_8888)
            try {
                base.setPixels(pixels, 0, width, 0, 0, width, height)
                Canvas(base).drawBitmap(top, null, RectF(0f, 0f, width.toFloat(), height.toFloat()),
                    Paint(Paint.FILTER_BITMAP_FLAG))
                base.getPixels(pixels, 0, width, 0, 0, width, height)
            } finally {
                top.recycle()
                base.recycle()
            }
        }

        fun foreground(artwork: PerfectIconArtwork, illustration: Boolean = false): Foreground {
            val mask = MaskBitmapIO.createGeneratedArtwork(pixels, width, height, artwork.tones)
            // Validate the source before transparent margins can disguise a flat placeholder.
            if (!AospMonochromeMaskStrategy.hasUsableGlyph(mask, mask.config == Bitmap.Config.ARGB_8888)) {
                mask.recycle()
                return Foreground(null)
            }
            return Foreground(mask, artwork, illustration)
        }
    }

    private fun decode(bytes: ByteArray): Raster {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Unreadable Perfect Icons foreground")
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > 512) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IOException("Unreadable Perfect Icons foreground")
        return try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            Raster(pixels, bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }
}
