package com.jerrey.monoicon.theme.render

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfectIconStyleTest {
    @Test fun dominantToneUsesCoverageInsteadOfCountingTransparentPaddingOrFaintEdges() {
        for (dark in listOf(false, true)) {
            val body = if (dark) 0 else 0xffffff
            val detail = body xor 0xffffff
            val pixels = IntArray(64 * 64) { detail }
            for (y in 8 until 56) for (x in 8 until 56) {
                pixels[y * 64 + x] = when {
                    x in 30..33 && y in 30..33 -> 0
                    x in 34..37 && y in 27..36 -> (255 shl 24) or detail
                    x in 20..43 && y in 20..43 -> (255 shl 24) or body
                    else -> (8 shl 24) or detail
                }
            }
            val original = pixels.copyOf()
            assertEquals(dark, PerfectIconStyle.measure(pixels, 64, 64).darkInk)
            assertArrayEquals(original, pixels)
        }
    }

    @Test fun differentAdaptiveInsetsConvergeOnTheDefaultGeneratedArtworkExtent() {
        val size = 192
        val target = 0.65f
        for (inset in listOf(0, 18, 36, 48)) {
            val pixels = IntArray(size * size)
            for (y in inset until size - inset) for (x in inset until size - inset) {
                pixels[y * size + x] = -1
            }
            val style = PerfectIconStyle.measure(pixels, size, size)
            assertEquals(target, (size - 2 * inset) * style.scale / size, 0.0001f)
            assertFalse(style.darkInk)
        }
    }

    @Test fun maximumResolutionDoesNotOverflowTheToneBalance() {
        val dark = IntArray(512 * 512) { 0xff000000.toInt() }
        assertTrue(PerfectIconStyle.measure(dark, 512, 512).darkInk)
        assertFalse(PerfectIconStyle.measure(IntArray(dark.size) { -1 }, 512, 512).darkInk)
    }

    @Test fun whiteLetteringOnATintedMarkStaysProminentAndOnlyDetailedCoversUseTheFullRamp() {
        val letters = IntArray(100 * 100) { i ->
            when (i % 10) {
                in 0..4 -> 0
                in 5..7 -> 0xff202020.toInt()
                else -> -1
            }
        }
        val branding = PerfectIconStyle.measure(letters, 100, 100)
        assertFalse(branding.darkInk)
        assertFalse(branding.illustration)
        val cover = IntArray(100 * 100) { 0xff000000.toInt() or ((it % 256) * 0x010101) }
        assertTrue(PerfectIconStyle.measure(cover, 100, 100).illustration)
        assertFalse(PerfectIconStyle.measure(IntArray(100 * 100) { if (it < 3500) -1 else -0x1000000 },
            100, 100).illustration)
    }
}
