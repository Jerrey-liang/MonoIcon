package com.jerrey.monoicon.theme.mask

import kotlin.math.abs
import kotlin.math.roundToInt

/** Extract an embedded glyph from an opaque square or rounded-square plate. */
internal object ArtworkSeparation {
    private const val SOLID = 248
    private const val MIN_SIDE = 16
    private const val MIN_CONTRAST = 48
    private const val FULL_COVERAGE = 64

    /**
     * ARGB in and out. Keep the original polarity, including white artwork.
     * A null result leaves the caller's original pixels and geometry intact.
     */
    fun extract(pixels: IntArray, width: Int, height: Int): IntArray? {
        if (width < MIN_SIDE || height < MIN_SIDE || width.toLong() * height != pixels.size.toLong()) return null
        val box = findPlate(pixels, width, height) ?: return null
        val field = estimate(pixels, width, box) ?: return null
        if (field.deviation > 14) return neutralInk(pixels, width, box)
        val output = IntArray(pixels.size)
        var strong = 0
        var edges = 0
        var rim = 0
        for (y in box.top..box.bottom) for (x in box.left..box.right) {
            val i = y * width + x
            val pixel = pixels[i]
            if (pixel ushr 24 < SOLID) continue
            val base = field.color(x, y)
            val delta = distance(pixel, base)
            if (delta <= field.noise) continue
            // Exclude thin perimeter keylines baked into some launcher assets.
            if (delta < FULL_COVERAGE && box.nearEdge(pixels, width, x, y)) continue
            if (x == box.left || x == box.right || y == box.top || y == box.bottom) rim++
            if (delta >= MIN_CONTRAST) {
                strong++
                if (x > box.left && distance(pixel, pixels[i - 1]) >= 12) edges++
                if (y > box.top && distance(pixel, pixels[i - width]) >= 12) edges++
            }
            output[i] = matte(pixels, i, width, base, delta, field.noise)
        }
        // A residual gradient, a stray pixel, or a nearly full-bleed image is
        // insufficient evidence to replace the original artwork.
        val area = box.width * box.height
        if (strong !in area / 100..area - area / 4 || edges < box.width / 2) return null
        if (rim > box.width) {
            // Some rasterizers bake a darker one-pixel shadow into the
            // perimeter. Never trim through a high-contrast frame or motif.
            var interior = 0
            for (y in box.top..box.bottom) for (x in box.left..box.right) {
                val i = y * width + x
                if (output[i] == 0) continue
                val delta = distance(pixels[i], field.color(x, y))
                if (box.nearEdge(pixels, width, x, y)) {
                    // Two overlapping edge shadows can make the corner pixel
                    // darker than either side. A continuous strong frame still vetoes trimming.
                    val corner = (x == box.left || x == box.right) && (y == box.top || y == box.bottom)
                    if (delta >= 96 && (!corner || delta >= 128)) return null
                    output[i] = 0
                } else if (delta >= MIN_CONTRAST) interior++
            }
            if (interior < area / 100) return null
        }
        return output
    }

    private class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width = right - left + 1
        val height = bottom - top + 1
        val inset = maxOf(1, minOf(width, height) / 25)

        fun nearEdge(pixels: IntArray, stride: Int, x: Int, y: Int): Boolean {
            val i = y * stride + x
            return x - left < inset || right - x < inset || y - top < inset || bottom - y < inset ||
                pixels[i - inset] ushr 24 < SOLID || pixels[i + inset] ushr 24 < SOLID ||
                pixels[i - inset * stride] ushr 24 < SOLID || pixels[i + inset * stride] ushr 24 < SOLID
        }
    }

    // The AOSP legacy wrapper can add substantial transparent padding. Measure
    // the underlying image, and reject cutouts, discs and irregular silhouettes.
    private fun findPlate(pixels: IntArray, width: Int, height: Int): Box? {
        var left = width
        var right = -1
        var top = height
        var bottom = -1
        var count = 0
        for (y in 0 until height) {
            val row = y * width
            var first = 0
            while (first < width && pixels[row + first] ushr 24 < SOLID) first++
            if (first == width) continue
            var last = width - 1
            while (last > first && pixels[row + last] ushr 24 < SOLID) last--
            // A real alpha gap belongs to existing transparent artwork.
            if (bottom >= 0 && y != bottom + 1) return null
            for (x in first + 1 until last) if (pixels[row + x] ushr 24 < SOLID) return null
            count += last - first + 1
            left = minOf(left, first)
            right = maxOf(right, last)
            top = minOf(top, y)
            bottom = y
        }
        val box = Box(left, top, right, bottom)
        val side = minOf(box.width, box.height)
        if (side < MIN_SIDE || side < maxOf(box.width, box.height) * 0.9f ||
            count < box.width * box.height * 0.88f
        ) return null
        return box
    }

    private class Channel(val offset: Float, val dx: Float, val dy: Float, val dxy: Float) {
        fun value(x: Int, y: Int) = (offset + dx * x + (dy + dxy * x) * y).roundToInt().coerceIn(0, 255)
    }

    private class Field(val r: Channel, val g: Channel, val b: Channel) {
        var deviation = 0
        val noise get() = maxOf(4, deviation + 3)
        fun color(x: Int, y: Int) = (r.value(x, y) shl 16) or (g.value(x, y) shl 8) or b.value(x, y)
    }

    /**
     * The median change across opposite sides estimates each slope even if a
     * shadow or part of the motif reaches one edge. Variation of that slope
     * along the edge gives the cross term of a four-corner gradient.
     */
    private fun estimate(pixels: IntArray, width: Int, box: Box): Field? {
        val left = box.left + box.inset
        val right = box.right - box.inset
        val top = box.top + box.inset
        val bottom = box.bottom - box.inset
        val samples = IntArray(2 * (box.width + box.height))
        var count = 0
        fun pair(first: Int, last: Int) {
            if (pixels[first] ushr 24 < SOLID || pixels[last] ushr 24 < SOLID) return
            samples[count++] = first
            samples[count++] = last
        }
        for (y in top..bottom) pair(y * width + left, y * width + right)
        val split = count
        for (x in left..right) pair(top * width + x, bottom * width + x)
        if (split < box.height || count - split < box.width) return null
        val values = FloatArray(count)
        val cx = (left + right) * 0.5f
        val cy = (top + bottom) * 0.5f
        fun median(n: Int): Float {
            values.sort(0, n)
            return values[n / 2]
        }
        fun channel(shift: Int): Channel {
            fun component(i: Int) = pixels[samples[i]] ushr shift and 255
            fun slope(start: Int, end: Int, span: Int): Float {
                var n = 0
                for (i in start until end step 2) values[n++] = (component(i + 1) - component(i)).toFloat()
                return median(n) / span
            }
            val dx = slope(0, split, right - left)
            val dy = slope(split, count, bottom - top)
            var n = 0
            for (i in 0 until count step 2) {
                val horizontal = i < split
                val offset = if (horizontal) samples[i] / width - cy else samples[i] % width - cx
                if (abs(offset) < box.width * 0.15f) continue
                val span = if (horizontal) right - left else bottom - top
                val slope = (component(i + 1) - component(i)).toFloat() / span
                values[n++] = (slope - if (horizontal) dx else dy) / offset
            }
            val cross = if (n == 0) 0f else median(n)
            val sx = dx - cross * cy
            val sy = dy - cross * cx
            for (i in 0 until count) {
                val x = samples[i] % width
                val y = samples[i] / width
                values[i] = component(i) - sx * x - (sy + cross * x) * y
            }
            return Channel(median(count), sx, sy, cross)
        }
        val field = Field(channel(16), channel(8), channel(0))
        // A smooth gradient can still cross many channel levels per pixel on
        // a small raster. At larger sizes frequent jumps indicate texture.
        val smoothStep = maxOf(5, 255 / minOf(box.width, box.height) + 1)
        var rough = 0
        for (i in 0 until count) {
            val index = samples[i]
            values[i] = distance(pixels[index], field.color(index % width, index / width)).toFloat()
            if (i >= 2 && i !in split..split + 1 &&
                distance(pixels[index], pixels[samples[i - 2]]) > smoothStep
            ) rough++
        }
        if (rough > count / 8) return null
        values.sort(0, count)
        field.deviation = values[count * 4 / 5].toInt()
        if (field.deviation > 14) {
            // One part of a logo may obscure a whole side. Only trust a
            // constant plate when that colour also fills the interior.
            dominantPlate(pixels, width, box, samples, count)?.let { return it }
        }
        return field
    }

    private fun dominantPlate(pixels: IntArray, width: Int, box: Box, samples: IntArray, count: Int): Field? {
        // Boyer-Moore majority vote on the exact RGB value. Verify both
        // support counts separately, allowing for slight compression noise.
        var votes = 0
        var base = 0
        for (i in 0 until count) {
            val rgb = pixels[samples[i]] and 0xffffff
            if (votes == 0) base = rgb
            votes += if (rgb == base) 1 else -1
        }
        var matches = 0
        for (i in 0 until count) if (distance(pixels[samples[i]], base) <= 12) matches++
        if (matches * 3 < count * 2) return null
        matches = 0
        for (y in box.top..box.bottom) for (x in box.left..box.right) {
            val pixel = pixels[y * width + x]
            if (pixel ushr 24 >= SOLID && distance(pixel, base) <= 12) matches++
        }
        if (matches * 5 < box.width * box.height * 2) return null
        fun constant(shift: Int) = Channel((base ushr shift and 255).toFloat(), 0f, 0f, 0f)
        return Field(constant(16), constant(8), constant(0)).apply { deviation = 9 }
    }

    // A saturated gradient need not follow a bilinear colour model. A
    // neutral mark still has all three channels near the same endpoint.
    // Require an empty band between the mark and a smooth coloured field.
    private fun neutralInk(pixels: IntArray, width: Int, box: Box): IntArray? {
        val area = box.width * box.height
        var white = 0
        var black = 0
        for (y in box.top..box.bottom) for (x in box.left..box.right) {
            val p = pixels[y * width + x]
            if (p ushr 24 < SOLID) continue
            if (minimum(p) >= 225) white++
            if (minimum(p.inv()) >= 225) black++
        }
        val light = white > black
        if (maxOf(white, black) !in area / 16..area / 2 || minOf(white, black) > area / 100) return null
        fun strength(pixel: Int) = minimum(if (light) pixel else pixel.inv())
        var middle = 0
        var rough = 0
        var edge = 0
        var strongEdges = 0
        val output = IntArray(pixels.size)
        for (y in box.top..box.bottom) for (x in box.left..box.right) {
            val i = y * width + x
            val p = pixels[i]
            if (p ushr 24 < SOLID) continue
            val ink = strength(p)
            if (ink in 137..204) middle++
            if (x > box.left && y > box.top) {
                for (side in 0..1) {
                    val q = pixels[if (side == 0) i - 1 else i - width]
                    if (q ushr 24 < SOLID) continue
                    val other = strength(q)
                    if (ink <= 136 && other <= 136 && distance(p, q) > 48) rough++
                    if ((ink >= 170) != (other >= 170) && abs(ink - other) >= 24) strongEdges++
                }
            }
            if (ink <= 136) continue
            if (box.nearEdge(pixels, width, x, y)) {
                // A white strip along a rounded edge is likely the plate.
                // Dark silhouettes may rest on a shadow at the bottom.
                if (light) return null
                edge++
            }
            val alpha = ((ink - 136) * 255 / 69).coerceAtMost(255)
            output[i] = (alpha shl 24) or (p and 0xffffff)
        }
        if (middle > area / 24 || rough > area / 40 || strongEdges < box.width ||
            edge > box.inset * box.width * 3 / 2
        ) return null
        return output
    }

    private fun minimum(pixel: Int) = minOf(pixel ushr 16 and 255, pixel ushr 8 and 255, pixel and 255)

    // RGB distance also sees two colours with the same luminance. Apply the
    // test everywhere, including enclosed holes disconnected from the border.
    private fun distance(a: Int, b: Int) = maxOf(
        abs((a ushr 16 and 255) - (b ushr 16 and 255)),
        abs((a ushr 8 and 255) - (b ushr 8 and 255)),
        abs((a and 255) - (b and 255)),
    )

    private fun matte(pixels: IntArray, i: Int, width: Int, base: Int, delta: Int, noise: Int): Int {
        val pixel = pixels[i]
        if (delta >= 248) return pixel
        if (i >= width && i < pixels.size - width && i % width in 1 until width - 1) {
            var nearest = 255
            var farthest = 0
            var foreground = pixel
            for (side in 0..3) {
                val neighbor = when (side) {
                    0 -> i - 1
                    1 -> i + 1
                    2 -> i - width
                    else -> i + width
                }
                val q = pixels[neighbor]
                if (q ushr 24 < SOLID) continue
                val d = distance(q, base)
                nearest = minOf(nearest, d)
                if (d > farthest) {
                    farthest = d
                    foreground = q
                }
            }
            // Undo antialiasing against the old plate only if the local colour
            // is actually on the line segment from background to foreground.
            if (nearest <= noise + 2 && farthest > maxOf(MIN_CONTRAST, delta + 4) &&
                matches(base, foreground, pixel, delta, farthest)
            ) {
                val alpha = (delta * (pixel ushr 24) + farthest / 2) / farthest
                return (alpha shl 24) or (foreground and 0xffffff)
            }
        }
        if (delta >= FULL_COVERAGE) return pixel
        // Smoothstep keeps faint shadows and avoids a hard contour where the
        // fitted background and the original plate differ by a few levels.
        val fraction = (delta - noise).toFloat() / (FULL_COVERAGE - noise)
        val alpha = ((pixel ushr 24) * fraction * fraction * (3 - 2 * fraction)).roundToInt()
        return if (alpha == 0) 0 else (alpha shl 24) or (pixel and 0xffffff)
    }

    private fun matches(base: Int, foreground: Int, pixel: Int, delta: Int, farthest: Int): Boolean {
        for (shift in 0..16 step 8) {
            val bg = base ushr shift and 255
            val fg = foreground ushr shift and 255
            val src = pixel ushr shift and 255
            if (abs((src - bg) * farthest - (fg - bg) * delta) > 5 * farthest) return false
        }
        return true
    }
}
