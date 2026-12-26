package com.jerrey.monoicon.theme.mask

import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GeneratedToneRangeTest {
    @Test
    fun reusedRangeMatchesIndependentPixelMapping() {
        val random = Random(824)
        repeat(128) { sample ->
            val pixels = IntArray(257) { index ->
                val alpha = when {
                    sample % 4 == 0 -> random.nextInt(32)
                    index < 50 -> 31
                    sample % 4 == 1 -> 32
                    else -> random.nextInt(256)
                }
                val rgb = if (sample % 4 == 2 && index >= 50) 0x888888 else random.nextInt(0x1000000)
                (alpha shl 24) or rgb
            }
            val visible = pixels.any { it ushr 24 >= 32 }
            val selected = pixels.filter { it ushr 24 >= if (visible) 32 else 1 }
            val low = selected.minOf(::tone)
            val high = selected.maxOf(::tone)
            val adjustedLow = selected.minOf { (tone(it) + uncertainty(it)).coerceAtMost(255) }
            val adjustedHigh = selected.maxOf { (tone(it) - uncertainty(it)).coerceAtLeast(0) }
            val multi = adjustedHigh - adjustedLow >= 12
            val expected = pixels.map { pixel ->
                when {
                    !multi -> pixel
                    pixel ushr 24 == 0 -> 0
                    else -> {
                        val width = high - low
                        val value = ((tone(pixel) - low).coerceIn(0, width) * 255 + width / 2) / width
                        (pixel and -0x1000000) or (value * 0x010101)
                    }
                }
            }.toIntArray()
            val range = GeneratedMaskProcessor.analyze(pixels)
            assertEquals(visible, range.hasVisiblePixels)
            assertEquals(multi, GeneratedMaskProcessor.mapMultiToneInPlace(pixels, range))
            assertArrayEquals(expected, pixels)
        }
    }

    private fun tone(pixel: Int): Int =
        ((pixel ushr 16 and 255) * 2126 + (pixel ushr 8 and 255) * 7152 + (pixel and 255) * 722 + 5000) / 10000

    private fun uncertainty(pixel: Int): Int {
        val alpha = pixel ushr 24
        return if (alpha == 255) 0 else (254 + alpha) / alpha
    }
}
