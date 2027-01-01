package com.jerrey.monoicon.theme.render

import android.graphics.Bitmap
import androidx.core.graphics.ColorUtils
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import com.jerrey.monoicon.theme.mask.MaskStrategy

/** Palette-independent measurements of the visible adaptive foreground. */
internal class PerfectIconStyle private constructor(mask: Bitmap, private val metrics: Metrics) {
    data class Metrics(val scale: Float, val darkInk: Boolean, val illustration: Boolean)

    val scale get() = metrics.scale
    val darkInk get() = metrics.darkInk
    val cutout by lazy {
        GeneratedTonePalette.Cutout(GeneratedInk(darkInk, 1f)).mask(mask)
    }

    /** Map the more prominent source tone to the glyph, regardless of palette polarity. */
    fun colorMatrix(foreground: Int, background: Int): FloatArray {
        // A detailed cover needs the full palette ramp in both themes. Reversing
        // light and shade here would turn the portrait into a photographic negative.
        if (metrics.illustration) return GeneratedTonePalette.colorMatrix(foreground, background)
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
            if (mask.config == Bitmap.Config.ALPHA_8) {
                val scale = scale(MaskBitmapIO.read(mask), mask.width, mask.height)
                return PerfectIconStyle(mask, Metrics(scale, darkInk = true, illustration = false))
            }
            val pixels = IntArray(mask.width * mask.height)
            mask.getPixels(pixels, 0, mask.width, 0, 0, mask.width, mask.height)
            return PerfectIconStyle(mask, measure(pixels, mask.width, mask.height))
        }

        fun measure(pixels: IntArray, width: Int, height: Int): Metrics {
            // Use the same visible extent as generated artwork at its default margin.
            // This is a fixed normalization, independent of the generated-only sliders.
            var balance = 0L
            val ink = GeneratedInk.Measure()
            val bands = IntArray(16)
            var solid = 0
            val alpha = ByteArray(pixels.size) { i ->
                val coverage = pixels[i] ushr 24
                val tone = pixels[i] ushr 16 and 255
                ink.add(pixels[i])
                if (coverage >= 192) {
                    solid++
                    bands[tone / 16]++
                }
                // The mask already contains normalized grayscale. Weight by coverage
                // so transparent padding and antialiased edges cannot dominate the logo.
                balance += (tone * 2 - 255) * coverage
                coverage.toByte()
            }
            val scale = scale(alpha, width, height)
            // Only dense, multi-level images qualify. A two-tone emblem keeps
            // its high contrast even if its silhouette fills the entire frame.
            val illustration = solid >= pixels.size * 0.42f && bands.count { it > solid / 200 } >= 9
            val darkInk = illustration || (ink.result()?.dark ?: (balance < 0L))
            return Metrics(scale, darkInk, illustration)
        }

        private fun scale(alpha: ByteArray, width: Int, height: Int): Float =
            GeneratedIconBorder.fromAlpha(alpha, width, height)?.glyphScale(
                width.toFloat(), height.toFloat(), minOf(width, height) / 2f, ratio = 1f,
            ) ?: 1f
    }
}
