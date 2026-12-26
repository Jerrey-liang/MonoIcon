package com.jerrey.monoicon.theme.render

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Rounds the artwork's occupied rectangle, independently of the surrounding icon plate. */
internal class GeneratedArtworkShape private constructor(
    private val alpha: ByteArray,
    private val width: Int,
    private val left: Int,
    private val top: Int,
    private val right: Int,
    private val bottom: Int,
) {
    /** Retains authored offsets, holes and tones; only corner coverage is removed. */
    fun roundedAlpha(radiusFraction: Float): ByteArray {
        val fraction = normalizeRadiusFraction(radiusFraction)
        val result = alpha.copyOf()
        if (fraction == 0f) return result
        val radius = minOf(right - left, bottom - top) * fraction
        val centerX = (left + right) / 2f
        val centerY = (top + bottom) / 2f
        val innerHalfWidth = (right - left) / 2f - radius
        val innerHalfHeight = (bottom - top) / 2f - radius
        // The four corners share coverage, but each uses its own source alpha.
        // On odd dimensions the center row or column may be written twice.
        val extent = ceil(radius).toInt()
        for (y in top until top + extent) {
            val upper = y * width
            val lower = (bottom - 1 - (y - top)) * width
            val dy = maxOf(abs(y + 0.5f - centerY) - innerHalfHeight, 0f)
            for (x in left until left + extent) {
                val dx = maxOf(abs(x + 0.5f - centerX) - innerHalfWidth, 0f)
                val distance = sqrt(dx * dx + dy * dy)
                // Distance decreases toward the center, so the remaining cells are fully covered.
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
                if (covered == SAMPLES * SAMPLES) continue
                val mirrored = right - 1 - (x - left)
                result[upper + x] = coverage(upper + x, covered)
                result[upper + mirrored] = coverage(upper + mirrored, covered)
                result[lower + x] = coverage(lower + x, covered)
                result[lower + mirrored] = coverage(lower + mirrored, covered)
            }
        }
        return result
    }

    private fun coverage(index: Int, count: Int): Byte {
        if (count == 0) return 0
        val original = alpha[index].toInt() and 255
        return (original * count / (SAMPLES * SAMPLES).toFloat()).roundToInt().toByte()
    }

    companion object {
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
