package com.jerrey.monoicon.theme.mask

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import kotlin.math.round

/**
 * Separates uniform backgrounds from artwork before clipping to the adaptive icon mask.
 * Single-tone glyphs can use alpha alone. Tonal artwork keeps luminance in RGB.
 */
object AospMonochromeFactory {

    private const val SILHOUETTE_MIN_TRANSPARENT_FRACTION = 0.05f
    private const val SILHOUETTE_MAX_FG_GRAY_STD = 20f
    private const val HAZE_THRESHOLD = 64
    private const val MIN_VISIBLE_ALPHA = 32

    /** Intermediate square size for a requested output size (AOSP mBitmapSize). */
    internal fun flatSize(targetSize: Int): Int {
        val size = targetSize.coerceAtLeast(1)
        val extraInset = AdaptiveIconDrawable.getExtraInsetFraction()
        val viewportScale = 1.0 / ((extraInset * 2.0) + 1.0)
        return round(size * 2.0 * viewportScale).toInt().coerceAtLeast(1)
    }

    /** Preserve source coverage and tone separately, then apply AOSP geometry. */
    fun wrap(drawable: AdaptiveIconDrawable, targetSize: Int): Bitmap? {
        val flatSize = flatSize(targetSize)
        val backgroundArtwork = hasBackgroundArtwork(drawable, targetSize)
        val foreground = if (backgroundArtwork) null else foregroundPixels(drawable, flatSize)
        return finishLayers(drawable, targetSize, foreground, backgroundArtwork)
    }

    /** Reuse the exact ARGB pixels inspected for the silhouette decision. */
    internal fun adaptiveMask(drawable: AdaptiveIconDrawable, targetSize: Int): Pair<Bitmap, Int>? {
        val size = flatSize(targetSize)
        val backgroundArtwork = hasBackgroundArtwork(drawable, targetSize)
        val pixels = if (backgroundArtwork) null else foregroundPixels(drawable, size)
        val foreground = drawable.foreground
        val range = pixels?.let { GeneratedMaskProcessor.analyze(it) }
        if (pixels != null && range?.singleTone == false && coversViewport(pixels, size)) {
            // Some adaptive icons put the whole legacy square into their foreground.
            // Respect already separated layers and the adaptive viewport on fallback.
            SeparatedArtwork.fromPixels(pixels, size, targetSize)?.let {
                return it to MaskStrategy.SOURCE_SEPARATED
            }
        }
        // Tonal artwork cannot be a silhouette, so it needs no bounding box or gray variance.
        if (pixels != null && foreground != null && range != null && range.hasVisiblePixels &&
            range.singleTone && foregroundStructure(pixels, size, range.singleTone).useSilhouette
        ) {
            // Keep the original ALPHA_8 draw for silhouettes. Its rasterization
            // can differ from the alpha channel of an ARGB canvas.
            return renderForegroundSilhouette(foreground, targetSize)?.let {
                it to MaskStrategy.SOURCE_AOSP_ADAPTIVE_SILHOUETTE
            }
        }
        return finishLayers(drawable, targetSize, pixels, backgroundArtwork, range)?.let {
            it to MaskStrategy.SOURCE_AOSP_ADAPTIVE
        }
    }

    private fun coversViewport(pixels: IntArray, size: Int): Boolean {
        // A badge deliberately inset inside an adaptive foreground is artwork,
        // even if that badge happens to be a square with text on top of it.
        val inset = size / 6
        val far = size - 1 - inset
        val mid = size / 2
        return pixels[inset * size + mid] ushr 24 >= 240 && pixels[far * size + mid] ushr 24 >= 240 &&
            pixels[mid * size + inset] ushr 24 >= 240 && pixels[mid * size + far] ushr 24 >= 240
    }

    private fun foregroundPixels(drawable: AdaptiveIconDrawable, size: Int): IntArray? {
        val bitmap = drawable.foreground?.let { renderLayer(it, size) } ?: return null
        return try { readColors(bitmap) } finally { bitmap.recycle() }
    }

    private fun finishLayers(
        drawable: AdaptiveIconDrawable, targetSize: Int, foregroundPixels: IntArray?, backgroundArtwork: Boolean,
        range: GeneratedMaskProcessor.ToneRange? = foregroundPixels?.let { GeneratedMaskProcessor.analyze(it) },
    ): Bitmap? {
        val flatSize = flatSize(targetSize)
        val finished = if (foregroundPixels != null && range?.hasVisiblePixels == true) {
            MaskBitmapIO.createGeneratedArtwork(foregroundPixels, flatSize, flatSize, range)
        } else {
            // A real background motif needs the original SRC_OVER composition.
            // Only flatten in this branch, reusing any discarded foreground scratch.
            val flat = renderFlat(drawable, flatSize) ?: return null
            val pixels = try {
                readColors(flat, foregroundPixels ?: IntArray(flatSize * flatSize))
            } finally {
                flat.recycle()
            }
            if (backgroundArtwork || hasDistinctVisibleColors(pixels)) {
                MaskBitmapIO.createGeneratedArtwork(pixels, flatSize, flatSize)
            } else {
                MaskBitmapIO.create(generateMonoAlpha(pixels, flatSize, targetSize), flatSize, flatSize)
            }
        }
        return try { rasterizeClipped(finished, targetSize) } finally { finished.recycle() }
    }

    private fun readColors(bitmap: Bitmap): IntArray = readColors(bitmap, IntArray(bitmap.width * bitmap.height))

    private fun readColors(bitmap: Bitmap, pixels: IntArray): IntArray {
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels
    }

    private fun hasDistinctVisibleColors(pixels: IntArray): Boolean {
        var firstRgb = -1
        for (pixel in pixels) {
            if (pixel ushr 24 < MIN_VISIBLE_ALPHA) continue
            val rgb = pixel and 0xFFFFFF
            if (firstRgb < 0) firstRgb = rgb else if (rgb != firstRgb) return true
        }
        return false
    }

    /**
     * Empty, uniform, and smooth opaque gradient backgrounds are plain plates.
     * Color or alpha structure may carry artwork, including equal-luminance
     * colors and partially transparent shapes. Hidden RGB in fully transparent
     * pixels is ignored. If a layer cannot be inspected, preserve it rather than
     * taking a foreground-only shortcut that could discard source information.
     */
    fun hasBackgroundArtwork(drawable: AdaptiveIconDrawable, targetSize: Int): Boolean {
        val background = drawable.background ?: return false
        val bitmap = runCatching { renderLayer(background, flatSize(targetSize)) }.getOrNull() ?: return true
        return try {
            // An inset plate can have transparent margins entirely in the adaptive
            // overscan. Only inspect the portion rasterizeClipped can sample, plus
            // one pixel for bilinear filtering at the edge of the viewport.
            val size = targetSize.coerceAtLeast(1)
            val expansion = (size * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
            val inset = (bitmap.width * expansion / (size + 2 * expansion) - 1).coerceAtLeast(0)
            val side = bitmap.width - 2 * inset
            val pixels = IntArray(side * side)
            bitmap.getPixels(pixels, 0, side, inset, inset, side, side)
            fun visibleColor(pixel: Int): Int = if ((pixel ushr 24) == 0) 0 else pixel
            val first = visibleColor(pixels[0])
            pixels.any { visibleColor(it) != first } &&
                !GeneratedBackgroundPlate.isSmoothPlate(pixels, side, side)
        } catch (_: Throwable) {
            true
        } finally {
            bitmap.recycle()
        }
    }

    /** Flattens background + foreground (transparent prefill; alpha = coverage). */
    private fun renderFlat(drawable: AdaptiveIconDrawable, size: Int): Bitmap? {
        return try {
            // A fresh ARGB_8888 bitmap is transparent black, so pixels not
            // covered by any layer keep RGB=0 (the same grayscale value as
            // AOSP's opaque black prefill) while the alpha channel records
            // coverage — used to exclude prefill from the stretch statistics.
            val flat = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(flat)
            drawable.background?.let {
                drawLayer(it, canvas, size)
            }
            drawable.foreground?.let {
                drawLayer(it, canvas, size)
            }
            flat
        } catch (_: Throwable) {
            null
        }
    }

    internal fun renderLayer(drawable: Drawable, size: Int): Bitmap? {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        return try {
            drawLayer(drawable, Canvas(bitmap), size)
            bitmap
        } catch (_: Throwable) {
            bitmap.recycle()
            null
        }
    }

    private fun drawLayer(drawable: Drawable, canvas: Canvas, size: Int) {
        val previous = Rect(drawable.bounds)
        try {
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
        } finally {
            drawable.bounds = previous
        }
    }

    /** Stretch covered pixels and suppress pale background haze when the edge indicates inversion. */
    private fun generateMonoAlpha(pixels: IntArray, size: Int, targetSize: Int): ByteArray {
        val gray = ByteArray(pixels.size)
        var min = 255
        var max = 0
        for (i in pixels.indices) {
            val p = pixels[i]
            val g = (((p ushr 16) and 0xFF) + ((p ushr 8) and 0xFF) + (p and 0xFF)) / 3
            gray[i] = g.toByte()
            if (p ushr 24 != 0) {
                min = minOf(min, g)
                max = maxOf(max, g)
            }
        }

        if (min < max) {
            val range = (max - min).toFloat()

            // Visible-viewport outer ring: the viewport is the center 2/3 of
            // the flat; sample its outermost `bandRows` rows on both sides
            // (the AOSP band size, relocated to where the plate really is).
            val bandRows = (size - targetSize.coerceIn(1, size)) / 2
            val viewportTop = size / 6
            var edgeSum = 0L
            var edgeCount = 0
            val firstBand = viewportTop until minOf(viewportTop + bandRows, size - viewportTop)
            val secondBand = (size - viewportTop - bandRows).coerceAtLeast(viewportTop) until (size - viewportTop)
            for (y in firstBand) {
                val row = y * size
                for (x in 0 until size) {
                    edgeSum += (gray[row + x].toInt() and 0xFF)
                    edgeCount++
                }
            }
            for (y in secondBand) {
                val row = y * size
                for (x in 0 until size) {
                    edgeSum += (gray[row + x].toInt() and 0xFF)
                    edgeCount++
                }
            }
            val flip = if (edgeCount > 0) {
                val edgeAverage = edgeSum.toDouble() / edgeCount
                edgeMapped(edgeAverage, min, max) > 0.5
            } else {
                false
            }

            // Only these gray levels are possible for non-prefill pixels.
            // Keep the original float rounding, including half-to-even ties.
            val alphaByGray = ByteArray(max - min + 1) { offset ->
                val stretched = round((offset * 255f) / range).toInt().coerceIn(0, 255)
                val value = if (flip) 255 - stretched else stretched
                if (flip && value < HAZE_THRESHOLD) 0 else value.toByte()
            }
            for (i in gray.indices) {
                gray[i] = if (pixels[i] ushr 24 == 0) 0 else alphaByGray[(gray[i].toInt() and 255) - min]
            }
        }
        // min == max: AOSP leaves the bytes unchanged (flat grayscale pass-through).
        return gray
    }

    /** AOSP flip predicate: (edgeAverage - min) / range > 0.5. */
    internal fun edgeMapped(edgeAverage: Double, min: Int, max: Int): Double =
        if (min < max) (edgeAverage - min) / (max - min) else 0.0

    /**
     * `ClippedMonoDrawable.draw()`: InsetDrawable(-extraInset) + clip to the
     * adaptive-icon mask path.
     */
    fun rasterizeClipped(mono: Bitmap, targetSize: Int): Bitmap? {
        return try {
            val size = targetSize.coerceAtLeast(1)
            val inset = InsetDrawable(
                MonoBitmapDrawable(mono),
                -AdaptiveIconDrawable.getExtraInsetFraction(),
            )
            // Generated tonal artwork carries source alpha AND grayscale RGB.
            // Authored alpha masks retain their existing single-channel format.
            val config = if (mono.config == Bitmap.Config.ALPHA_8) Bitmap.Config.ALPHA_8 else Bitmap.Config.ARGB_8888
            val result = Bitmap.createBitmap(size, size, config)
            val canvas = Canvas(result)
            val maskPath = iconMaskPath(size)
            val save = if (maskPath != null) {
                canvas.save()
                canvas.clipPath(maskPath)
                canvas.saveCount - 1
            } else {
                -1
            }
            inset.setBounds(0, 0, size, size)
            inset.draw(canvas)
            if (save >= 0) canvas.restoreToCount(save)
            result
        } catch (_: Throwable) {
            null
        }
    }

    /** Threshold foreground coverage before applying the adaptive icon clip. */
    fun renderForegroundSilhouette(drawable: Drawable, targetSize: Int): Bitmap? {
        val flatSize = flatSize(targetSize)
        val raw: Bitmap = try {
            val bmp = Bitmap.createBitmap(flatSize, flatSize, Bitmap.Config.ALPHA_8)
            val canvas = Canvas(bmp)
            drawLayer(drawable, canvas, flatSize)
            bmp
        } catch (_: Throwable) {
            null
        } ?: return null
        var mono: Bitmap? = null
        return try {
            val mapped = MaskBitmapIO.read(raw)
            for (i in mapped.indices) {
                mapped[i] = if ((mapped[i].toInt() and 255) >= MIN_VISIBLE_ALPHA) 255.toByte() else 0
            }
            mono = MaskBitmapIO.create(mapped, flatSize, flatSize)
            rasterizeClipped(mono, targetSize)
        } catch (_: Throwable) {
            null
        } finally {
            mono?.takeUnless { it.isRecycled }?.recycle()
            raw.takeUnless { it.isRecycled }?.recycle()
        }
    }

    /**
     * Measure transparency in the full layer and the glyph bounds. A small colored
     * detail can have low grayscale variance, so check the tone range separately.
     */
    internal fun foregroundStructure(
        pixels: IntArray, size: Int, singleTone: Boolean = GeneratedMaskProcessor.isSingleTone(pixels),
    ): ForegroundStructure {
        var left = size
        var right = -1
        var top = size
        var bottom = -1
        var opaqueCount = 0
        var sum = 0.0
        var sumSq = 0.0
        var i = 0
        for (y in 0 until size) {
            val beforeRow = opaqueCount
            for (x in 0 until size) {
                val p = pixels[i++]
                if (p ushr 24 < MIN_VISIBLE_ALPHA) continue
                opaqueCount++
                left = minOf(left, x)
                right = maxOf(right, x)
                // Every qualifying pixel is in the final bounding box. Adding
                // them in row order preserves the original floating-point sums.
                val g = (((p ushr 16) and 0xFF) + ((p ushr 8) and 0xFF) + (p and 0xFF)) / 3.0
                sum += g
                sumSq += g * g
            }
            if (opaqueCount != beforeRow) {
                top = minOf(top, y)
                bottom = y
            }
        }
        val flatTransparentFraction = 1f - opaqueCount.toFloat() / pixels.size
        if (opaqueCount == 0) return ForegroundStructure(flatTransparentFraction, 0f, 0f, true)

        val bboxArea = (bottom - top + 1) * (right - left + 1)
        val bboxTransparentFraction = 1f - opaqueCount.toFloat() / bboxArea
        val mean = sum / opaqueCount
        val variance = (sumSq / opaqueCount) - mean * mean
        return ForegroundStructure(
            flatTransparentFraction = flatTransparentFraction,
            bboxTransparentFraction = bboxTransparentFraction,
            grayStd = kotlin.math.sqrt(variance.coerceAtLeast(0.0)).toFloat(),
            isSingleTone = singleTone,
        )
    }

    /** Foreground structure metrics + the silhouette branch decision. */
    data class ForegroundStructure(
        val flatTransparentFraction: Float,
        val bboxTransparentFraction: Float,
        val grayStd: Float,
        val isSingleTone: Boolean,
    ) {
        val useSilhouette: Boolean
            get() = flatTransparentFraction >= SILHOUETTE_MIN_TRANSPARENT_FRACTION &&
                bboxTransparentFraction >= SILHOUETTE_MIN_TRANSPARENT_FRACTION &&
                grayStd < SILHOUETTE_MAX_FG_GRAY_STD && isSingleTone
    }

    /**
     * Platform adaptive-icon mask path at the requested size. AOSP obtains it
     * from a scratch AdaptiveIconDrawable; `getIconMask()` is hidden API, so
     * it is reflected with the documented cubic squircle as fallback. Null
     * means "skip clipping" — the plate corners are transparent anyway.
     */
    private fun iconMaskPath(size: Int): Path? {
        val reflected = try {
            val crop = AdaptiveIconDrawable(ColorDrawable(Color.BLACK), null)
            crop.setBounds(0, 0, size, size)
            val method = AdaptiveIconDrawable::class.java.getDeclaredMethod("getIconMask")
            method.isAccessible = true
            method.invoke(crop) as? Path
        } catch (_: Throwable) {
            null
        }
        return reflected ?: defaultSquirclePath(size)
    }

    /** The documented default AdaptiveIconDrawable mask (100×100 cubic squircle). */
    private fun defaultSquirclePath(size: Int): Path? {
        return try {
            val s = size / 100f
            Path().apply {
                moveTo(50f * s, 0f)
                cubicTo(10f * s, 0f, 0f, 10f * s, 0f, 50f * s)
                cubicTo(0f, 90f * s, 10f * s, 100f * s, 50f * s, 100f * s)
                cubicTo(90f * s, 100f * s, 100f * s, 90f * s, 100f * s, 50f * s)
                cubicTo(100f * s, 10f * s, 90f * s, 0f, 50f * s, 0f)
                close()
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Minimal bitmap-backed drawable used by the inset raster step. */
    private class MonoBitmapDrawable(private val bitmap: Bitmap) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        override fun draw(canvas: Canvas) {
            if (!bitmap.isRecycled) {
                canvas.drawBitmap(bitmap, null, bounds, paint)
            }
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
