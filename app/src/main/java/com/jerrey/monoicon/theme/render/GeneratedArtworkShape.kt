package com.jerrey.monoicon.theme.render

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Rounds the artwork independently of the surrounding icon plate. */
internal class GeneratedArtworkShape private constructor(
    private val alpha: ByteArray,
    private val width: Int,
    private val left: Int,
    private val top: Int,
    private val right: Int,
    private val bottom: Int,
) {
    fun roundedAlpha(radiusFraction: Float): ByteArray {
        val fraction = normalizeRadiusFraction(radiusFraction)
        if (fraction == 0f) return alpha.copyOf()
        if (hasSolidBody()) return roundedBounds(fraction)

        // A handset or several calculator symbols have no common rectangular edge.
        // Only the ends of exposed horizontal runs can form a real outside corner.
        val result = alpha.copyOf()
        for (y in top until bottom) {
            val row = y * width
            var x = left
            while (x < right) {
                while (x < right && alpha[row + x].toInt() == 0) x++
                val start = x
                while (x < right && alpha[row + x].toInt() != 0) x++
                if (x - start < MIN_EDGE) continue
                roundEnd(result, start, y, 1, x - start, fraction)
                roundEnd(result, x - 1, y, -1, x - start, fraction)
            }
        }
        return result
    }

    // A solid tile can use the full slider range. Each row must cover the
    // inscribed capsule, with no gap separating it from a corner detail.
    private fun hasSolidBody(): Boolean {
        val radius = minOf(right - left, bottom - top) / 2f
        for (y in top until bottom) {
            val dy = maxOf(0f, radius - minOf(y - top, bottom - 1 - y) - 0.5f)
            val inset = (radius - sqrt(radius * radius - dy * dy)).roundToInt()
            val row = y * width
            var x = left
            while (x < left + inset && alpha[row + x].toInt() == 0) x++
            while (x < right && supportsCorner(row + x)) x++
            if (x < right - inset) return false
            while (x < right) if (alpha[row + x++].toInt() != 0) return false
        }
        return true
    }

    // Faint shadows left by background separation cannot hold a stroke together.
    private fun supportsCorner(index: Int) = (alpha[index].toInt() and 255) >= 32

    private fun roundEnd(result: ByteArray, x: Int, y: Int, dx: Int, length: Int, fraction: Float) {
        val index = y * width + x
        val above = y > top && alpha[index - width].toInt() != 0
        val below = y + 1 < bottom && alpha[index + width].toInt() != 0
        if (above == below) return
        val dy = if (below) width else -width
        val limit = minOf(length, if (below) bottom - y else y - top + 1)
        val exposed = if (below) y == top else y == bottom - 1
        val side = strokeWidth(index, dx, dy, limit, exposed)
        if (side < MIN_EDGE) return

        // An already softened end starts a few pixels inside its vertical edge.
        // Find that edge over the first half of the stroke. Keep this independent
        // of the slider so the arc never shifts as the radius changes.
        val reach = (side + 1) / 2
        val available = minOf(reach, if (dx > 0) x - left else right - 1 - x)
        var inset = 0
        for (row in 0 until reach) {
            val start = index + row * dy
            var gap = false
            for (i in 1..available) {
                if (alpha[start - i * dx].toInt() == 0) gap = true
                else {
                    // A separate mark or a continuing stroke is not a corner.
                    if (gap || i == reach) return
                    inset = maxOf(inset, i)
                }
            }
        }
        val corner = index - inset * dx
        rasterizeCorner(side, side, fraction) { u, v, covered ->
            val pixel = corner + u * dx + v * dy
            result[pixel] = coverage(pixel, covered)
        }
    }

    // Grow a filled square inwards until the first hole, join or turn. The
    // radius can then reach at most half the local thickness, even on a frame.
    private fun strokeWidth(index: Int, dx: Int, dy: Int, limit: Int, outerRow: Boolean): Int {
        for (side in 1 until limit) {
            val horizontal = index + dx * side
            val vertical = index + dy * side
            if (!outerRow && alpha[horizontal - dy].toInt() != 0) return side
            if (alpha[vertical].toInt() == 0) return side
            for (i in 1..side) {
                if (!supportsCorner(horizontal + dy * i) || !supportsCorner(vertical + dx * i)) return side
            }
        }
        return limit
    }

    /** Symmetric fast path for an uninterrupted rectangular body. */
    private fun roundedBounds(fraction: Float): ByteArray {
        val result = alpha.copyOf()
        // The four corners share coverage, but each uses its own source alpha.
        // On odd dimensions the center row or column may be written twice.
        rasterizeCorner(right - left, bottom - top, fraction) { u, v, covered ->
            val upper = (top + v) * width
            val lower = (bottom - 1 - v) * width
            val x = left + u
            val mirrored = right - 1 - u
            result[upper + x] = coverage(upper + x, covered)
            result[upper + mirrored] = coverage(upper + mirrored, covered)
            result[lower + x] = coverage(lower + x, covered)
            result[lower + mirrored] = coverage(lower + mirrored, covered)
        }
        return result
    }

    private inline fun rasterizeCorner(w: Int, h: Int, fraction: Float, apply: (Int, Int, Int) -> Unit) {
        val radius = minOf(w, h) * fraction
        val centerX = w / 2f
        val centerY = h / 2f
        val innerHalfWidth = centerX - radius
        val innerHalfHeight = centerY - radius
        val extent = ceil(radius).toInt()
        for (y in 0 until extent) {
            val dy = maxOf(abs(y + 0.5f - centerY) - innerHalfHeight, 0f)
            for (x in 0 until extent) {
                val dx = maxOf(abs(x + 0.5f - centerX) - innerHalfWidth, 0f)
                val distance = sqrt(dx * dx + dy * dy)
                if (distance <= radius - PIXEL_HALF_DIAGONAL) break
                var covered = 0
                if (distance < radius + PIXEL_HALF_DIAGONAL) {
                    for (sampleY in 0 until SAMPLES) {
                        val sy = y + (sampleY + 0.5f) / SAMPLES
                        val cornerY = maxOf(abs(sy - centerY) - innerHalfHeight, 0f)
                        for (sampleX in 0 until SAMPLES) {
                            val sx = x + (sampleX + 0.5f) / SAMPLES
                            val cornerX = maxOf(abs(sx - centerX) - innerHalfWidth, 0f)
                            if (cornerX * cornerX + cornerY * cornerY <= radius * radius) covered++
                        }
                    }
                }
                if (covered != SAMPLES * SAMPLES) apply(x, y, covered)
            }
        }
    }

    private fun coverage(index: Int, count: Int): Byte {
        if (count == 0) return 0
        val original = alpha[index].toInt() and 255
        return (original * count / (SAMPLES * SAMPLES).toFloat()).roundToInt().toByte()
    }

    companion object {
        private const val MIN_EDGE = 3
        private const val SAMPLES = 4
        private const val PIXEL_HALF_DIAGONAL = 0.707107f

        fun normalizeRadiusFraction(value: Float): Float =
            if (value.isFinite()) value.coerceIn(0f, 0.5f) else 0f

        /** Transparent bitmap padding is excluded from the adjustable pattern. */
        fun fromAlpha(alpha: ByteArray, width: Int, height: Int): GeneratedArtworkShape? {
            require(width > 0 && height > 0 && alpha.size == width * height)
            var left = width
            var top = height
            var right = 0
            var bottom = 0
            for (y in 0 until height) {
                val row = y * width
                var first = 0
                while (first < width && alpha[row + first].toInt() == 0) first++
                if (first == width) continue
                var last = width - 1
                while (alpha[row + last].toInt() == 0) last--
                left = minOf(left, first)
                top = minOf(top, y)
                right = maxOf(right, last + 1)
                bottom = y + 1
            }
            return if (right <= left || bottom <= top) null
            else GeneratedArtworkShape(alpha.copyOf(), width, left, top, right, bottom)
        }
    }
}
