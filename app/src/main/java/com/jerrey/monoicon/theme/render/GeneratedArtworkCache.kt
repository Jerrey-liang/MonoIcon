package com.jerrey.monoicon.theme.render

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import java.lang.ref.WeakReference

/** Keep cutouts independent of the current palette and share them across clones. */
internal fun GeneratedTonePalette.Cutout.mask(source: Bitmap): Bitmap =
    MaskBitmapIO.create(MaskBitmapIO.coverage(source, ::coverage), source.width, source.height)

/** One immutable source per recipe. Only live drawables retain rounded bitmaps. */
internal class GeneratedArtworkCache(
    private val source: Bitmap,
    val separated: Boolean = false,
    val live: LiveIconArtwork? = null,
) {
    class Rounded(val radius: Float, val mask: Bitmap, val footprint: GeneratedIconBorder?, base: GeneratedArtworkCache) {
        val shadow by lazy { Shadow(mask) }
        val cutout by lazy { base.cutoutMask(mask) }
    }

    /** A small, palette-independent blur. Bitmap paint shadows can produce a hard
     * duplicate of the mark on software canvases, including exported PNGs. */
    class Shadow(source: Bitmap) {
        val bitmap: Bitmap
        private val size = minOf(source.width, 80)
        private val offset = IntArray(2)

        init {
            val small = Bitmap.createScaledBitmap(source, size, size, true)
            val paint = Paint().apply {
                maskFilter = BlurMaskFilter(size * 0.06f, BlurMaskFilter.Blur.NORMAL)
            }
            bitmap = try {
                small.extractAlpha(paint, offset)
            } finally {
                if (small !== source) small.recycle()
            }
        }

        fun position(glyph: RectF, side: Float, out: RectF) {
            val scale = glyph.width() / size
            val x = glyph.left + offset[0] * scale
            val y = glyph.top + offset[1] * scale + side * 0.035f
            out.set(x, y, x + bitmap.width * scale, y + bitmap.height * scale)
        }
    }

    val shadow by lazy { Shadow(source) }

    private class Original(val footprint: GeneratedIconBorder?, val ink: GeneratedInk?)

    private val original by lazy {
        val width = source.width
        val height = source.height
        val measure = if (separated || live != null || source.config != Bitmap.Config.ARGB_8888) null
            else GeneratedInk.Measure()
        val alpha = if (measure == null) MaskBitmapIO.read(source) else MaskBitmapIO.coverage(source) {
            measure.add(it)
            it ushr 24
        }
        Original(GeneratedIconBorder.fromAlpha(alpha, width, height, separated), measure?.result())
    }

    val footprint get() = original.footprint
    val ink get() = if (separated || live != null) null else original.ink
    val cutout by lazy { cutoutMask(source) }

    private fun cutoutMask(mask: Bitmap): Bitmap = GeneratedTonePalette.Cutout(ink).mask(mask)

    private var last: WeakReference<Rounded>? = null

    @Synchronized
    fun rounded(radius: Float): Rounded? {
        if (radius <= 0f) return null
        last?.get()?.let { if (it.radius == radius && !it.mask.isRecycled) return it }

        val width = source.width
        val height = source.height
        // Reuse the ARGB read for both coverage and the final color channels.
        val pixels = if (source.config == Bitmap.Config.ALPHA_8) null else {
            IntArray(width * height).also { source.getPixels(it, 0, width, 0, 0, width, height) }
        }
        val alpha = if (pixels == null) MaskBitmapIO.read(source)
            else ByteArray(pixels.size) { (pixels[it] ushr 24).toByte() }
        val shape = GeneratedArtworkShape.fromAlpha(alpha, width, height) ?: return null
        val coverage = shape.roundedAlpha(radius)
        val mask = if (pixels == null) MaskBitmapIO.create(coverage, width, height) else {
            for (i in pixels.indices) {
                pixels[i] = (pixels[i] and 0x00ffffff) or (coverage[i].toInt() shl 24)
            }
            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
        return Rounded(radius, mask, GeneratedIconBorder.fromAlpha(coverage, width, height, separated), this).also {
            last = WeakReference(it)
        }
    }
}
