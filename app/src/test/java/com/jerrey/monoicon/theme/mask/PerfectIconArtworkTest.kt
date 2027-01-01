package com.jerrey.monoicon.theme.mask

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfectIconArtworkTest {
    private fun gray(tone: Int, alpha: Int = 255) = (alpha shl 24) or (tone * 0x010101)

    @Test fun aLowerEdgeMotifRetainsTheWholeSilhouetteDespiteFaintPixelsOutsideIt() {
        val pixels = IntArray(100 * 100) { gray(0, 9) }
        for (y in 32 until 100) for (x in 6 until 80) pixels[y * 100 + x] = gray(255)
        val before = pixels.copyOf()
        val artwork = requireNotNull(PerfectIconArtwork.measure(pixels, 100, 100))
        assertEquals(43f, artwork.centerX, 0f)
        assertEquals(66f, artwork.centerY, 0f)
        assertEquals(74, artwork.extent)
        assertTrue(artwork.tones.singleTone)
        assertFalse(artwork.fragment)
        assertArrayEquals(before, pixels)
    }

    @Test fun faintOutliersCannotCompressTheMainTones() {
        val pixels = IntArray(64 * 64) { if (it % 5 == 0) gray(237) else gray(255) }
        pixels[3] = gray(171, 64)
        val tones = requireNotNull(PerfectIconArtwork.measure(pixels, 64, 64)).tones
        assertEquals(237, tones.low)
        assertEquals(255, tones.high)
        assertTrue(GeneratedMaskProcessor.mapMultiToneInPlace(pixels, tones))
        assertEquals(gray(0), pixels[0])
        assertEquals(gray(255), pixels[1])
        assertEquals(64, pixels[3] ushr 24)
    }

    @Test fun isolatedFaintEdgePixelsDoNotShrinkTextOrEraseTranslucentArtwork() {
        val text = IntArray(100 * 100)
        for (y in 40 until 60) for (x in 25 until 75) text[y * 100 + x] = gray(255)
        text[0] = gray(100, 40)
        text[text.lastIndex] = gray(100, 40)
        val before = text.copyOf()
        val result = requireNotNull(PerfectIconArtwork.measure(text, 100, 100))
        assertEquals(50, result.extent)
        assertEquals(50f, result.centerX, 0f)
        assertArrayEquals(before, text)
        val soft = requireNotNull(PerfectIconArtwork.measure(IntArray(100) { gray(0, 40) }, 10, 10))
        assertEquals(10, soft.extent)
    }

    @Test fun distantBadgesNeedAnIllustrationCheckWhileNormalLogosKeepTheirWeight() {
        val sparse = IntArray(100 * 100)
        for (y in 16 until 24) for (x in 16 until 24) {
            sparse[y * 100 + x] = gray(255)
            sparse[(y + 60) * 100 + x + 60] = gray(255)
        }
        val corners = requireNotNull(PerfectIconArtwork.measure(sparse, 100, 100))
        assertFalse(corners.fragment)
        assertTrue(corners.possibleOverlay)
        assertTrue(corners.hairlines)
        for (y in 25 until 75) for (x in 25 until 75) sparse[y * 100 + x] = gray(255)
        val logo = requireNotNull(PerfectIconArtwork.measure(sparse, 100, 100))
        assertFalse(logo.possibleOverlay)
        assertFalse(logo.hairlines)
    }

    @Test fun rareButRealDetailsRemainWhenTheBodyIsOneTone() {
        val pixels = IntArray(64 * 64) { gray(255) }
        pixels[1024] = gray(0)
        val tones = requireNotNull(PerfectIconArtwork.measure(pixels, 64, 64)).tones
        assertFalse(tones.singleTone)
        assertEquals(0, tones.low)
        assertEquals(255, tones.high)
    }

    @Test fun illustrationRecoveryRejectsEmptyPlatesSmoothGradientsAndTwoTonePatterns() {
        val side = 128
        fun illustration(color: (Int, Int) -> Int) = PerfectIconArtwork.isIllustration(
            IntArray(side * side) { color(it % side, it / side) }, side, side,
        )
        assertFalse(illustration { _, _ -> 0 })
        assertFalse(illustration { _, _ -> gray(180) })
        assertFalse(illustration { x, y -> gray(x + y) })
        assertFalse(illustration { x, y -> gray(((x / 4 + y / 4) % 2) * 255) })
        assertFalse(illustration { x, y -> if (x > 96 && y > 96) gray((x * y) % 256) else 0 })
        assertTrue(illustration { x, y -> if (x in 24..103 && y in 24..103) gray((x * y) % 256) else 0 })
    }

    @Test fun onlyDetachedFragmentsNeedAnotherSourceAndRecoveredPlatesMustHaveMargins() {
        fun rectangle(x: Int, y: Int, w: Int, h: Int): PerfectIconArtwork {
            val pixels = IntArray(100 * 100)
            for (row in y until y + h) for (column in x until x + w) pixels[row * 100 + column] = -1
            return requireNotNull(PerfectIconArtwork.measure(pixels, 100, 100))
        }
        assertTrue(rectangle(64, 66, 14, 15).fragment)
        assertFalse(rectangle(42, 42, 16, 16).fragment)
        assertFalse(rectangle(25, 23, 50, 15).fragment)
        assertTrue(rectangle(25, 25, 50, 50).usableAsRecoveredMark)
        assertFalse(rectangle(0, 0, 100, 100).usableAsRecoveredMark)
        assertFalse(rectangle(66, 66, 14, 15).usableAsRecoveredMark)
        assertNull(PerfectIconArtwork.measure(IntArray(64), 8, 8))
    }
}
