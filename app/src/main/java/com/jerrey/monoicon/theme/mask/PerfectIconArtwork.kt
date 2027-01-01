package com.jerrey.monoicon.theme.mask

/** The upstream foreground can be offset, or extend outside an adaptive icon's viewport. */
internal class PerfectIconArtwork private constructor(
    val centerX: Float,
    val centerY: Float,
    val extent: Int,
    val tones: GeneratedMaskProcessor.ToneRange,
    val fragment: Boolean,
    val possibleOverlay: Boolean,
    val hairlines: Boolean,
    val usableAsRecoveredMark: Boolean,
) {
    companion object {
        fun measure(pixels: IntArray, width: Int, height: Int): PerfectIconArtwork? {
            require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong())
            val original = GeneratedMaskProcessor.analyze(pixels)
            if (!original.hasVisiblePixels) return null
            var left = width
            var top = height
            var right = 0
            var bottom = 0
            var coverage = 0L
            var central = 0L
            var faint = 0L
            val centerXRange = width * 38 / 100 until width * 62 / 100
            val centerYRange = height * 38 / 100 until height * 62 / 100
            val histogram = if (original.singleTone) null else LongArray(256)
            for (y in 0 until height) for (x in 0 until width) {
                val pixel = pixels[y * width + x]
                val alpha = pixel ushr 24
                if (alpha < 32) continue
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x + 1)
                bottom = maxOf(bottom, y + 1)
                coverage += alpha
                if (alpha < 64) faint += alpha
                if (x in centerXRange && y in centerYRange) central += alpha
                if (histogram != null) histogram[GeneratedMaskProcessor.luminance(pixel)] += alpha.toLong()
            }
            // A few nearly transparent pixels at the canvas edge can halve the
            // apparent size of a wordmark. Keep real shadows and soft drawings.
            if (faint > 0 && faint * 50 < coverage &&
                (left == 0 || top == 0 || right == width || bottom == height)) {
                left = width
                top = height
                right = 0
                bottom = 0
                for (i in pixels.indices) {
                    if (pixels[i] ushr 24 < 64) continue
                    val x = i % width
                    val y = i / width
                    left = minOf(left, x)
                    top = minOf(top, y)
                    right = maxOf(right, x + 1)
                    bottom = maxOf(bottom, y + 1)
                }
            }
            val centerX = (left + right) * 0.5f
            val centerY = (top + bottom) * 0.5f
            val extent = maxOf(right - left, bottom - top)
            val side = maxOf(width, height)
            val area = coverage.toFloat() / (pixels.size * 255f)
            val density = coverage.toFloat() / (extent * extent * 255f)
            // Some games put just a publisher badge or a stray piece of the
            // illustration in layer 1. Do not enlarge it into the entire icon.
            val outside = left >= width * 0.6f || right <= width * 0.4f ||
                top >= height * 0.6f || bottom <= height * 0.4f
            val overscan = left < width / 6 || top < height / 6 ||
                right > width - width / 6 || bottom > height - height / 6
            val fragment = outside && area < 0.08f && (extent <= side * 0.22f || overscan)
            // Several separate corner labels can span most of the canvas. A
            // sparse or hollow foreground is a hint to check the lower layer,
            // never a reason on its own to discard a valid logo.
            val possibleOverlay = central * 50 < coverage || (area < 0.025f && density < 0.12f) ||
                (extent < side * 0.26f && area < 0.035f)
            val recovered = left > 0 && top > 0 && right < width && bottom < height &&
                area in 0.03f..0.48f && extent.toFloat() in side * 0.28f..side * 0.82f &&
                centerX / width in 0.36f..0.64f && centerY / height in 0.36f..0.64f
            val tones = if (histogram == null) original else robustTones(histogram, coverage, original)
            return PerfectIconArtwork(centerX, centerY, extent, tones, fragment, possibleOverlay,
                hairlines = density < 0.05f, usableAsRecoveredMark = recovered)
        }

        /** Only for a missing foreground or a detached badge. A game may keep
         * its entire cover in the lower layer. A flat plate, smooth gradient or
         * isolated mark must not become an extra square behind the icon. */
        fun isIllustration(pixels: IntArray, width: Int, height: Int): Boolean {
            require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong())
            val bands = IntArray(16)
            var count = 0
            var edges = 0
            var left = width
            var right = 0
            var top = height
            var bottom = 0
            fun edge(i: Int, tone: Int) = pixels[i] ushr 24 >= 192 &&
                kotlin.math.abs(tone - GeneratedMaskProcessor.luminance(pixels[i])) > 20
            for (y in 0 until height) for (x in 0 until width) {
                val i = y * width + x
                if (pixels[i] ushr 24 < 192) continue
                left = minOf(left, x)
                right = maxOf(right, x + 1)
                top = minOf(top, y)
                bottom = maxOf(bottom, y + 1)
                val tone = GeneratedMaskProcessor.luminance(pixels[i])
                count++
                bands[tone / 16]++
                if (x > 0 && edge(i - 1, tone)) edges++
                if (y > 0 && edge(i - width, tone)) edges++
            }
            val extent = maxOf(right - left, bottom - top)
            return count >= pixels.size * 0.25f && count >= extent * extent * 0.75f &&
                (left + right) * 0.5f / width in 0.4f..0.6f &&
                (top + bottom) * 0.5f / height in 0.4f..0.6f &&
                bands.count { it > count / 200 } >= 4 && edges >= count * 0.008f
        }

        /** Ignore isolated color outliers at soft edges. If the remaining range is
         * too narrow, keep the original endpoints so even a tiny accent survives. */
        private fun robustTones(
            histogram: LongArray, coverage: Long, original: GeneratedMaskProcessor.ToneRange,
        ): GeneratedMaskProcessor.ToneRange {
            val tail = coverage / 200
            var low = 0
            var high = 255
            var sum = 0L
            while (sum + histogram[low] <= tail) sum += histogram[low++]
            sum = 0L
            while (sum + histogram[high] <= tail) sum += histogram[high--]
            if (high - low < maxOf(12, (original.high - original.low) / 5)) return original
            return GeneratedMaskProcessor.ToneRange(true, false, low, high)
        }
    }
}
