package com.jerrey.monoicon.theme.mask

/**
 * Pixel-only finishing for automatically generated masks. RGB describes artwork;
 * alpha describes coverage. In particular, an opaque white pixel is never a hole.
 * Author-provided monochrome masks must not pass through this processor.
 */
internal object GeneratedMaskProcessor {
    private const val VISIBLE_ALPHA = 32

    class ToneRange(
        val hasVisiblePixels: Boolean,
        val singleTone: Boolean,
        val low: Int,
        val high: Int,
    )

    /** The range belongs to the unchanged source pixels, never to a recomposited layer. */
    fun mapMultiToneInPlace(pixels: IntArray, range: ToneRange = analyze(pixels)): Boolean {
        if (range.singleTone) return false
        mapTonal(pixels, range.low, range.high)
        return true
    }

    fun isSingleTone(pixels: IntArray): Boolean = analyze(pixels).singleTone

    fun analyze(pixels: IntArray): ToneRange {
        var low = 255
        var high = 0
        var adjustedLow = 255
        var adjustedHigh = 0
        var minimumAlpha = 1
        for (pixel in pixels) {
            val coverage = alpha(pixel)
            if (coverage < minimumAlpha) continue
            // Once a visible pixel is found, the low-opacity prefix no longer
            // participates. Without one, keep the stats for every nonzero alpha.
            if (minimumAlpha == 1 && coverage >= VISIBLE_ALPHA) {
                minimumAlpha = VISIBLE_ALPHA
                low = 255
                high = 0
                adjustedLow = 255
                adjustedHigh = 0
            }
            val tone = luminance(pixel)
            low = minOf(low, tone)
            high = maxOf(high, tone)
            // Once the adjusted range is wide enough only the raw extrema can affect mapping.
            if (adjustedHigh - adjustedLow >= 12) continue
            // Unpremultiplication can expand one RGB byte to ceil(255 / alpha)
            // tone levels. Fully opaque pixels have no such uncertainty.
            val uncertainty = if (coverage < 255) (255 + coverage - 1) / coverage else 0
            adjustedLow = minOf(adjustedLow, (tone + uncertainty).coerceAtMost(255))
            adjustedHigh = maxOf(adjustedHigh, (tone - uncertainty).coerceAtLeast(0))
        }
        return ToneRange(minimumAlpha == VISIBLE_ALPHA, adjustedHigh - adjustedLow < 12, low, high)
    }

    private fun mapTonal(pixels: IntArray, low: Int, high: Int) {
        val range = high - low
        val rgbByTone = IntArray(256) { tone ->
            val mapped = ((tone - low).coerceIn(0, range) * 255 + range / 2) / range
            mapped * 0x010101
        }
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val coverage = pixel and -0x1000000
            pixels[i] = if (coverage == 0) 0 else coverage or rgbByTone[luminance(pixel)]
        }
    }

    /** Rec.709 weights on source sRGB channels; exact for neutral gray pixels. */
    internal fun luminance(pixel: Int): Int = (
        (pixel ushr 16 and 255) * 2126 + (pixel ushr 8 and 255) * 7152 +
            (pixel and 255) * 722 + 5000
        ) / 10000

    private fun alpha(pixel: Int): Int = pixel ushr 24
}
