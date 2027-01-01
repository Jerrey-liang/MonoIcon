package com.jerrey.monoicon.theme.render

import kotlin.math.abs

/** Builds a one-ink stencil from generated coverage and, when available, grayscale artwork. */
internal object SolidArtwork {
    private const val EDGE_CONTRAST = 36

    private fun ByteArray.v(i: Int) = this[i].toInt() and 255

    fun coverage(alpha: ByteArray, width: Int, height: Int, tone: ByteArray? = null): ByteArray {
        require(width > 0 && height > 0 && width.toLong() * height == alpha.size.toLong())
        require(tone == null || tone.size == alpha.size)
        var peak = 0
        for (i in alpha.indices) {
            peak = maxOf(peak, alpha.v(i))
            if (peak == 255) break
        }
        if (peak == 0) return ByteArray(alpha.size)

        // Keep secondary strokes drawn at about 40% opacity, even next to fully opaque ink.
        // Only pixels crossing the contour keep fractional coverage for anti-aliasing.
        val level = maxOf(1, (peak * 38 + 50) / 100)
        val result = ByteArray(alpha.size)
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            val a = alpha.v(i)
            if (a == 0) continue
            if (a == peak) {
                result[i] = -1
                continue
            }
            val l = if (x > 0) alpha.v(i - 1) else 0
            val r = if (x + 1 < width) alpha.v(i + 1) else 0
            val u = if (y > 0) alpha.v(i - width) else 0
            val d = if (y + 1 < height) alpha.v(i + width) else 0
            result[i] = when {
                a >= level && minOf(l, r) >= level && minOf(u, d) >= level -> 255
                a < level && maxOf(l, r) < level && maxOf(u, d) < level -> 0
                else -> contour(a - level, abs(l - r) + abs(u - d))
            }.toByte()
        }
        if (tone != null) Motif(result, tone, alpha, width, height).render()
        return result
    }

    private fun contour(delta: Int, slope: Int): Int {
        if (slope == 0) return if (delta >= 0) 255 else 0
        return (128 + delta * 255 / maxOf(1, slope * 3 / 8)).coerceIn(0, 255)
    }

    // Split the histogram at the midpoint of the two cluster means.
    private fun toneThreshold(histogram: IntArray, area: Int): Int? {
        val low = histogram.indexOfFirst { it != 0 }
        val high = histogram.indexOfLast { it != 0 }
        if (high - low < 32) return null
        var split = (low + high) / 2
        repeat(5) {
            var darkSum = 0L
            var lightSum = 0L
            var dark = 0
            for (v in low..high) {
                if (v <= split) {
                    darkSum += v.toLong() * histogram[v]
                    dark += histogram[v]
                } else lightSum += v.toLong() * histogram[v]
            }
            val next = ((darkSum / dark + lightSum / (area - dark)) / 2).toInt()
            if (next == split) return split
            split = next
        }
        return split
    }

    /** Analyze the visible artwork in its own coordinate space, independent of transparent margins. */
    private class Motif(
        val alpha: ByteArray,
        val tone: ByteArray,
        val sourceAlpha: ByteArray,
        val width: Int,
        val height: Int,
    ) {
        private var left = width
        private var right = 0
        private var top = height
        private var bottom = 0
        private var area = 0
        private val span get() = maxOf(right - left, bottom - top) + 1

        fun render() {
            val histogram = IntArray(256)
            val opacity = IntArray(16)
            for (y in 0 until height) for (x in 0 until width) {
                val i = y * width + x
                if (alpha.v(i) < 128) continue
                area++
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
                histogram[tone.v(i)]++
                opacity[sourceAlpha.v(i) / 16]++
            }
            if (area < 2) return
            val split = toneThreshold(histogram, area) ?: return
            var dark = 0
            for (value in 0..split) dark += histogram[value]
            renderDetails(split, dark > area / 2, opacity)
        }

        private fun renderDetails(split: Int, darkBody: Boolean, opacity: IntArray) {
            // Sample either side of a stroke. Discard the silhouette edge so that a soft
            // shadow or an antialiased outline alone cannot turn a logo into a drawing.
            val radius = maxOf(1, (span + 30) / 60)
            var interior = 0
            var structure = 0
            var ridges = 0
            val bands = IntArray(16)
            val dy = width * radius
            for (y in top + radius..bottom - radius) for (x in left + radius..right - radius) {
                val i = y * width + x
                if (alpha.v(i) < 128 || alpha.v(i - radius) < 128 || alpha.v(i + radius) < 128 ||
                    alpha.v(i - dy) < 128 || alpha.v(i + dy) < 128) continue
                val t = tone.v(i)
                val l = tone.v(i - radius) - t
                val r = tone.v(i + radius) - t
                val u = tone.v(i - dy) - t
                val d = tone.v(i + dy) - t
                interior++
                bands[t / 16]++
                if (maxOf(maxOf(abs(l), abs(r)), maxOf(abs(u), abs(d))) >= EDGE_CONTRAST) structure++
                if (maxOf(minOf(l, r), minOf(u, d)) >= 26) ridges++
            }
            if (structure == 0) return
            val square = span.toFloat() * span
            val tones = bands.count { it * 100 > interior }
            val framed = area >= alpha.size * 0.83f ||
                (area > square * 0.90f && (structure * 8 > interior || tones >= 9))
            val fineLines = bands.count { it * 150 > interior } >= 6 && ridges * 25 > interior
            val shading = tones >= 10 && ridges * 60 > interior && interior * 4 > area * 3
            val drawing = area > square * 0.50f && interior * 3 > area * 2 && structure * 5 > interior &&
                (fineLines || shading) && (!framed || !darkBody)
            val softShadow = opacity[15] * 3 < area * 2 && opacity.count { it * 100 > area } > 7 &&
                interior * 3 > area * 2 && structure * 4 > interior && ridges * 100 < interior
            when {
                drawing -> drawLines(split, lightInk = false, localContrast = true)
                softShadow -> drawLines(split, lightInk = false, localContrast = false)
                framed -> drawLines(split, lightInk = darkBody, localContrast = false)
                else -> separate(split, darkBody)
            }
        }

        // RGB is undefined at transparent pixels. Treat them as a continuation of the
        // current tone so that resampled corners do not acquire a dotted outline.
        private fun neighbor(i: Int, fallback: Int) = if (sourceAlpha[i].toInt() == 0) fallback else tone.v(i)

        // Illustrations need local contrast to retain dark strokes in light regions.
        // The summed area table keeps the cost linear regardless of the sampling radius.
        private fun drawLines(split: Int, lightInk: Boolean, localContrast: Boolean) {
            val radius = maxOf(2, span / 16)
            val stride = width + 1
            val sums = if (localContrast) IntArray((height + 1) * stride) else null
            if (sums != null) for (y in 0 until height) {
                var sum = 0
                for (x in 0 until width) {
                    val i = y * width + x
                    sum += if (alpha.v(i) >= 128) tone.v(i) else 255
                    sums[(y + 1) * stride + x + 1] = sums[y * stride + x + 1] + sum
                }
            }
            for (y in 0 until height) for (x in 0 until width) {
                val i = y * width + x
                if (alpha.v(i) == 0) continue
                val t = tone.v(i)
                var threshold = split
                if (sums != null) {
                    val x0 = maxOf(0, x - radius)
                    val x1 = minOf(width, x + radius + 1)
                    val y0 = maxOf(0, y - radius)
                    val y1 = minOf(height, y + radius + 1)
                    val sum = sums[y1 * stride + x1] - sums[y1 * stride + x0] -
                        sums[y0 * stride + x1] + sums[y0 * stride + x0]
                    val local = sum / ((x1 - x0) * (y1 - y0))
                    threshold = split.coerceIn(local - 17, local + 10)
                }
                val l = if (x > 0) neighbor(i - 1, t) else t
                val r = if (x < width - 1) neighbor(i + 1, t) else t
                val u = if (y > 0) neighbor(i - width, t) else t
                val d = if (y < height - 1) neighbor(i + width, t) else t
                val value = contour(if (lightInk) t - threshold else threshold - t, abs(l - r) + abs(u - d))
                alpha[i] = minOf(alpha.v(i), value).toByte()
            }
        }

        private fun separate(split: Int, darkBody: Boolean) {
            fun secondary(i: Int) = (tone.v(i) > split) == darkBody

            // Clear narrow seams between adjacent parts, away from the outer contour.
            // Check the middle of a thin stroke as well as its edges to avoid double lines.
            val reach = maxOf(1, (span + 60) / 120)
            val pad = maxOf(3, (span + 10) / 20)
            val diagonal = (pad * 7 + 5) / 10
            val body = ByteArray(alpha.size) { if (alpha.v(it) >= 128) 1 else 0 }
            fun inside(i: Int, d: Int) = body[i - d].toInt() != 0 && body[i + d].toInt() != 0
            fun contrast(i: Int, d: Int): Int {
                val a = tone.v(i - d)
                val b = tone.v(i + d)
                if (secondary(i)) return abs(a - b)
                val center = tone.v(i)
                val l = neighbor(i - 2 * d, center)
                val r = neighbor(i + 2 * d, center)
                val ridge = if (darkBody) center - maxOf(l, r) else minOf(l, r) - center
                return maxOf(abs(a - b), 2 * ridge)
            }
            for (y in pad until height - pad) for (x in pad until width - pad) {
                val i = y * width + x
                if (body[i].toInt() == 0) continue
                val step = maxOf(contrast(i, reach), contrast(i, reach * width))
                if (step < EDGE_CONTRAST || !inside(i, reach) || !inside(i, reach * width)) continue
                if (!inside(i, pad) || !inside(i, pad * width)) continue
                if (!inside(i, diagonal * (width + 1)) || !inside(i, diagonal * (width - 1))) continue
                alpha[i] = 0
            }

            // Flood only the secondary tone. A contrasting letter inside a logo becomes
            // plate color, while a detached stroke remains ink even if it has a faint rim.
            var queue: IntArray? = null
            for (start in body.indices) {
                if (body[start].toInt() != 1 || !secondary(start)) continue
                val pixels = queue ?: IntArray(area).also { queue = it }
                var head = 0
                var size = 0
                var free = 0
                var edges = 0
                var strong = 0
                fun push(i: Int) {
                    body[i] = 2
                    pixels[size++] = i
                }
                fun visit(i: Int, step: Int, available: Int) {
                    val j = i + step
                    when {
                        available == 0 || body[j].toInt() == 0 -> free++
                        body[j].toInt() == 2 -> return
                        secondary(j) -> push(j)
                        available <= reach || body[j + step * reach].toInt() == 0 -> free++
                        else -> {
                            edges++
                            if (alpha[i].toInt() == 0 || alpha[j].toInt() == 0 ||
                                abs(tone.v(i) - tone.v(j)) >= EDGE_CONTRAST) strong++
                        }
                    }
                }
                push(start)
                while (head < size) {
                    val i = pixels[head++]
                    val x = i % width
                    val y = i / width
                    visit(i, -1, x)
                    visit(i, 1, width - 1 - x)
                    visit(i, -width, y)
                    visit(i, width, height - 1 - y)
                }
                if (free * 4 < edges && strong * 2 > edges && size * 5 < area * 2) {
                    for (k in 0 until size) alpha[pixels[k]] = 0
                }
            }
        }
    }
}
