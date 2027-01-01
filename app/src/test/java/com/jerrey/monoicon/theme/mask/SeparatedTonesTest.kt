package com.jerrey.monoicon.theme.mask

import org.junit.Assert.*
import org.junit.Test

class SeparatedTonesTest {
    private fun shade(tone: Int, alpha: Int = 255) = (alpha shl 24) or (tone * 0x010101)

    @Test fun reversingTheSourceContrastPreservesTheExtractedInkAndTheHighlight() {
        fun normalized(invert: Boolean): IntArray {
            fun tone(gray: Int) = if (invert) 255 - gray else gray
            val glyph = intArrayOf(0, shade(tone(15)), shade(tone(40)), shade(tone(175)), 0)
            val original = glyph.copyOf().apply { this[0] = shade(tone(245)) }
            SeparatedTones.normalize(glyph, original)
            return glyph
        }
        val positive = normalized(false)
        assertArrayEquals(positive, normalized(true))
        assertEquals(shade(0), positive[1])
        assertTrue((positive[2] and 255) in 1..120)
        assertEquals(shade(216), positive[3])
        assertEquals(0, positive.last())
    }

    @Test fun roundingNoiseIsNotStretchedAndShadowsCannotSetTheContrast() {
        val glyph = intArrayOf(shade(40), shade(41), shade(42), shade(0, 17), shade(255, 40), 0)
        val original = glyph.copyOf().apply { this[5] = shade(240) }
        SeparatedTones.normalize(glyph, original)
        assertEquals(shade(0), glyph[0])
        assertTrue((glyph[2] and 255) in 1..4)
        assertEquals(17, glyph[3] ushr 24)
        assertEquals(40, glyph[4] ushr 24)
        assertEquals(0, glyph[5])
        assertEquals(shade(240), original.last())
    }

    @Test fun translucentWhiteDoesNotBecomeSolidAndDifferentHuesDoNotBreakUpAColorWheel() {
        val translucent = intArrayOf(0, shade(210), shade(228), shade(244))
        SeparatedTones.normalize(translucent, intArrayOf(shade(156), 0, 0, 0))
        val detail = translucent.map { it and 255 }
        assertTrue(detail[1] > detail[2] && detail[2] > detail[3] && detail[3] > 0)
        val spectrum = intArrayOf(0, 0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt())
        SeparatedTones.normalize(spectrum, intArrayOf(shade(250), 0, 0, 0))
        assertTrue(spectrum.drop(1).all { (it and 255) in 0..44 })
        assertEquals(0, spectrum.first())
    }

    @Test fun aSingleTonalMarkKeepsItsSoftBoundaryAndInteriorHoles() {
        val coverage = intArrayOf(0, 48, 191, 192, 255, 0)
        val glyph = IntArray(coverage.size) { i -> if (coverage[i] == 0) 0 else shade(255, coverage[i]) }
        val original = IntArray(glyph.size) { shade(7) }
        SeparatedTones.normalize(glyph, original)
        assertArrayEquals(IntArray(glyph.size) { coverage[it] shl 24 }, glyph)
    }

    @Test fun aSolidMulticolorLogoRetainsBoundariesBetweenItsSections() {
        val colors = intArrayOf(0xffdb4b35.toInt(), 0xff279345.toInt(), 0xff297ced.toInt(), 0xffffc100.toInt())
        val glyph = IntArray(128) { if (it < 100) colors[it / 25] else 0 }
        val original = IntArray(glyph.size) { shade(255) }
        SeparatedTones.normalize(glyph, original)
        assertTrue((glyph[75] and 255) - (glyph[0] and 255) >= 90)
        assertEquals(0, glyph.last())
    }

    @Test fun overlappingGradientSectionsKeepADistinctBoundaryWithoutBreakingTheSilhouette() {
        val glyph = IntArray(384) { i ->
            val ramp = i % 128
            when (i / 128) {
                0 -> 0xffff0000.toInt() or (ramp shl 8)
                1 -> 0xff00ff00.toInt() or (ramp shl 16)
                else -> 0xff0000ff.toInt() or (ramp shl 8)
            }
        }
        SeparatedTones.normalize(glyph, IntArray(glyph.size) { shade(255) })
        assertTrue(glyph.maxOf { it and 255 } in 96..120)
        assertTrue((glyph[191] and 255) - (glyph[319] and 255) > 65)
    }

    @Test fun tinyHighlightsDoNotWashOutALargeRaisedSurface() {
        val original = IntArray(100) { shade(15) }
        val glyph = IntArray(100) { if (it >= 80) 0 else if (it >= 76) shade(243) else shade(74) }
        SeparatedTones.normalize(glyph, original)
        assertTrue((glyph.first() and 255) in 96..155)
        assertEquals(shade(0), glyph[77])
    }
}
