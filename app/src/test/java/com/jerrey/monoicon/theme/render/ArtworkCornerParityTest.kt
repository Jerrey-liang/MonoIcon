package com.jerrey.monoicon.theme.render

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ArtworkCornerParityTest {
    @Test fun asymmetricArtworkMatchesFullRasterization() {
        val random = Random(42)
        for ((w, h) in listOf(1 to 1, 1 to 12, 3 to 5, 12 to 7, 31 to 31, 48 to 63, 192 to 192)) {
            val width = w + 9
            val height = h + 7
            val alpha = ByteArray(width * height)
            for (y in 2 until h + 2) for (x in 4 until w + 4) {
                alpha[y * width + x] = if (random.nextBoolean()) random.nextInt(256).toByte() else 0
            }
            alpha[2 * width + 4] = 109
            alpha[(h + 1) * width + w + 3] = 13
            val shape = requireNotNull(GeneratedArtworkShape.fromAlpha(alpha, width, height))
            for (step in 1..100) {
                val fraction = step / 200f
                assertArrayEquals("w=$w h=$h step=$step",
                    fullRaster(alpha, width, 4, 2, w + 4, h + 2, fraction), shape.roundedAlpha(fraction))
            }
        }
    }

    private fun fullRaster(
        alpha: ByteArray, width: Int, left: Int, top: Int, right: Int, bottom: Int, fraction: Float,
    ): ByteArray {
        val result = alpha.copyOf()
        val radius = minOf(right - left, bottom - top) * fraction
        val centerX = (left + right) / 2f
        val centerY = (top + bottom) / 2f
        val innerHalfWidth = (right - left) / 2f - radius
        val innerHalfHeight = (bottom - top) / 2f - radius
        for (y in top until bottom) for (x in left until right) {
            val index = y * width + x
            val original = alpha[index].toInt() and 255
            if (original == 0) continue
            val dx = maxOf(abs(x + 0.5f - centerX) - innerHalfWidth, 0f)
            val dy = maxOf(abs(y + 0.5f - centerY) - innerHalfHeight, 0f)
            val distance = sqrt(dx * dx + dy * dy)
            if (distance <= radius - PIXEL_HALF_DIAGONAL) continue
            if (distance >= radius + PIXEL_HALF_DIAGONAL) {
                result[index] = 0
                continue
            }
            // Supersample only edge cells. Interior coverage is byte-identical.
            var covered = 0
            for (sampleY in 0 until SAMPLES) for (sampleX in 0 until SAMPLES) {
                val sx = x + (sampleX + 0.5f) / SAMPLES
                val sy = y + (sampleY + 0.5f) / SAMPLES
                val cornerX = maxOf(abs(sx - centerX) - innerHalfWidth, 0f)
                val cornerY = maxOf(abs(sy - centerY) - innerHalfHeight, 0f)
                if (cornerX * cornerX + cornerY * cornerY <= radius * radius) covered++
            }
            result[index] = (original * covered / (SAMPLES * SAMPLES).toFloat()).roundToInt().toByte()
        }
        return result
    }

    private companion object {
        const val SAMPLES = 4
        const val PIXEL_HALF_DIAGONAL = 0.707107f
    }
}
