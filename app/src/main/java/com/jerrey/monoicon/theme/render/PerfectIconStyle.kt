package com.jerrey.monoicon.theme.render

import android.graphics.Bitmap
import androidx.core.graphics.ColorUtils
import com.jerrey.monoicon.theme.mask.MaskStrategy

/** Palette-independent measurements of the visible adaptive foreground. */
internal data class PerfectIconStyle(val scale: Float, val darkInk: Boolean) {
    /** Map the more prominent source tone to the glyph, regardless of palette polarity. */
    fun colorMatrix(foreground: Int, background: Int): FloatArray {
        val ink = ColorUtils.setAlphaComponent(foreground, 255)
        val plate = ColorUtils.setAlphaComponent(background, 255)
        // Keep secondary details legible on the plate. Leave a quarter of the
        // range for contrast with the main glyph, or split an already low-
        // contrast palette evenly if the requested ratio is unreachable.
        val minimum = ColorUtils.calculateMinimumAlpha(ink, plate, MIN_DETAIL_CONTRAST)
        val tint = if (minimum < 0) 128 else minOf(minimum, MAX_DETAIL_ALPHA)
        val detail = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(ink, tint), plate)
        val colors = if (darkInk) GeneratedTonePalette.Endpoints(ink, detail)
            else GeneratedTonePalette.Endpoints(detail, ink)
        return GeneratedTonePalette.colorMatrix(colors)
    }

    companion object {
        private const val MIN_DETAIL_CONTRAST = 3f
        private const val MAX_DETAIL_ALPHA = 192

        fun fromMask(source: Int?, mask: Bitmap): PerfectIconStyle? {
            if (source != MaskStrategy.SOURCE_PERFECT_ICONS) return null
            val pixels = IntArray(mask.width * mask.height)
            mask.getPixels(pixels, 0, mask.width, 0, 0, mask.width, mask.height)
            return measure(pixels, mask.width, mask.height)
        }

        fun measure(pixels: IntArray, width: Int, height: Int): PerfectIconStyle {
            // Use the same visible extent as generated artwork at its default margin.
            // This is a fixed normalization, independent of the generated-only sliders.
            var balance = 0L
            val alpha = ByteArray(pixels.size) { i ->
                val coverage = pixels[i] ushr 24
                val tone = pixels[i] ushr 16 and 255
                // The mask already contains normalized grayscale. Weight by coverage
                // so transparent padding and antialiased edges cannot dominate the logo.
                balance += (tone * 2 - 255) * coverage
                coverage.toByte()
            }
            val scale = GeneratedIconBorder.fromAlpha(alpha, width, height)?.glyphScale(
                width.toFloat(), height.toFloat(), minOf(width, height) / 2f, ratio = 1f,
            ) ?: 1f
            return PerfectIconStyle(scale, darkInk = balance < 0L)
        }
    }
}
