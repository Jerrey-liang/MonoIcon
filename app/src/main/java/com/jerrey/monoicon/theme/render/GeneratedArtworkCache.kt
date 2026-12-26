package com.jerrey.monoicon.theme.render

import android.graphics.Bitmap
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import java.lang.ref.WeakReference

/** One immutable source per recipe. Only live drawables retain rounded bitmaps. */
internal class GeneratedArtworkCache(private val source: Bitmap) {
    class Rounded(val radius: Float, val mask: Bitmap, val footprint: GeneratedIconBorder?)

    val footprint by lazy {
        GeneratedIconBorder.fromAlpha(MaskBitmapIO.read(source), source.width, source.height)
    }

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
        return Rounded(radius, mask, GeneratedIconBorder.fromAlpha(coverage, width, height)).also {
            last = WeakReference(it)
        }
    }
}
