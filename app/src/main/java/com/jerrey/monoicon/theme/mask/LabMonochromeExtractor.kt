package com.jerrey.monoicon.theme.mask

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable

/** Native alpha rendering and source-aware finishing for generic HyperOS bitmaps. */
object LabMonochromeExtractor {

    /** Native layers already encode coverage. Undo the adaptive icon inset before drawing. */
    fun extractPixelNativeMonochrome(drawable: Drawable, targetSize: Int): Bitmap? {
        val previous = Rect(drawable.bounds)
        return try {
            val size = targetSize.coerceAtLeast(1)
            val inset = InsetDrawable(
                drawable,
                -AdaptiveIconDrawable.getExtraInsetFraction(),
            )
            val result = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
            inset.setBounds(0, 0, size, size)
            inset.draw(Canvas(result))
            result
        } catch (_: Throwable) {
            null
        } finally {
            drawable.bounds = previous
        }
    }

    /** Coverage and tone remain independent for generic HyperOS bitmaps as well. */
    fun extractFromBitmap(bitmap: Bitmap): Bitmap? {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val range = GeneratedMaskProcessor.analyze(pixels)
        if (!range.hasVisiblePixels) return null
        return MaskBitmapIO.createGeneratedArtwork(pixels, width, height, range)
    }
}
