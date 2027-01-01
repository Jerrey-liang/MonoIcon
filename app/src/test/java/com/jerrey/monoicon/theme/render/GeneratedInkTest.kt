package com.jerrey.monoicon.theme.render

import kotlin.math.roundToInt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneratedInkTest {
    private fun gray(tone: Int, alpha: Int = 255) = (alpha shl 24) or (tone * 0x010101)

    private fun measure(vararg pixels: Int) = GeneratedInk.Measure().apply {
        for (pixel in pixels) add(pixel)
    }.result()

    @Test fun transparentPaddingAndFaintDarkFringesDoNotReverseWhiteInk() {
        val pixels = IntArray(1024) {
            when {
                it < 80 -> gray(255)
                it < 86 -> gray(206, 153)
                it < 90 -> gray(0, 46)
                it < 500 -> gray(0, 12)
                else -> 0
            }
        }
        val ink = requireNotNull(measure(*pixels))
        assertFalse(ink.dark)
        assertInkEndpoints(ink)
    }

    @Test fun crispWhiteLetteringTakesPriorityOverATintedEmblemButNotBlackAndWhiteArt() {
        val pixels = IntArray(100) { i ->
            when {
                i < 14 -> gray(255)
                i < 40 -> gray((i - 14) * 3)
                else -> 0
            }
        }
        val ink = requireNotNull(measure(*pixels))
        assertFalse(ink.dark)
        assertInkEndpoints(ink)
        val cutout = GeneratedTonePalette.Cutout(ink)
        assertTrue(cutout.coverage(gray(255)) > 2 * cutout.coverage(gray(40)))
        for (i in 14 until 40) pixels[i] = gray(0)
        assertNull(measure(*pixels))
    }

    @Test fun starsAndHighlightsKeepTheirTonesOnDarkArtwork() {
        val pixels = IntArray(1024) {
            when {
                it < 400 -> gray(8 + it % 28)
                it < 415 -> gray(133)
                it < 425 -> gray(255)
                else -> 0
            }
        }
        val ink = requireNotNull(measure(*pixels))
        assertTrue(ink.dark)
        assertInkEndpoints(ink)
        assertEquals(1f, ink.detailScale, 0f)
    }

    @Test fun translucentStrokesKeepDetailAndNeverPunchBeyondTheirCoverage() {
        val ink = requireNotNull(measure(0, gray(54, 160), gray(78, 160), gray(87, 160)))
        assertTrue(ink.dark)
        assertEquals(160f / 255f, ink.detailScale, 0.001f)
        val cutout = GeneratedTonePalette.Cutout(ink)
        fun punch(tone: Int) = cutout.coverage(gray(tone, 160))
        assertTrue(punch(54) in 120..160)
        assertTrue(punch(87) in 100 until punch(54))
    }

    @Test fun anEvenMidGrayUsesOnlyCoverage() {
        val ink = requireNotNull(measure(0, gray(123), gray(123, 80)))
        assertEquals(0f, ink.detailScale, 0f)
        assertInkEndpoints(ink)
    }

    @Test fun preserveBrightnessForPhotosGradientsAndTwoDistinctBlackAndWhiteMarks() {
        assertNull(measure(0, 0, 0))
        assertNull(measure(*IntArray(256) { gray(it) }))
        assertNull(measure(*IntArray(256) { if (it < 200) gray(it / 4) else gray(220) }))
        assertNull(measure(0, 0, gray(36), gray(96), gray(180), gray(255)))
        for (body in listOf(0, 255)) {
            val pixels = IntArray(1024) { if (it < 400) gray(body) else 0 }
            pixels[12] = gray(255 - body)
            assertNull(measure(*pixels))
        }
        assertArrayEquals(GeneratedTonePalette.colorMatrix(0, -1),
            GeneratedTonePalette.artworkMatrix(0, -1, null), 0f)
    }

    private fun assertInkEndpoints(ink: GeneratedInk) {
        val primary = if (ink.dark) 0 else 255
        for ((fg, bg) in listOf(0xff243352.toInt() to 0xffcadcf4.toInt(),
            0xffcadcf4.toInt() to 0xff243352.toInt())) {
            val matrix = GeneratedTonePalette.artworkMatrix(fg, bg, ink)
            assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f, 0f), matrix.copyOfRange(15, 20), 0f)
            for ((row, shift) in listOf(0 to 16, 5 to 8, 10 to 0)) {
                val actual = (matrix[row] * primary + matrix[row + 4]).roundToInt()
                assertEquals(fg ushr shift and 255, actual)
                if (ink.detailScale > 0f) assertTrue(kotlin.math.abs(matrix[row]) > 0.1f)
            }
        }
        val cutout = GeneratedTonePalette.Cutout(ink)
        for (alpha in listOf(0, 100, 255)) {
            assertEquals(alpha, cutout.coverage(gray(primary, alpha)))
        }
    }
}
