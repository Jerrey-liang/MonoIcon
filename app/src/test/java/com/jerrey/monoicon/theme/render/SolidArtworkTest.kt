package com.jerrey.monoicon.theme.render

import org.junit.Assert.*
import org.junit.Test

class SolidArtworkTest {
    private val width = 77
    private val height = 65
    private fun plane(value: (Int, Int) -> Int) =
        ByteArray(width * height) { value(it % width, it / width).toByte() }

    private fun ByteArray.at(x: Int, y: Int) = this[y * width + x].toInt() and 255

    @Test fun smoothToneAndOpacityChangesBecomeOneInkWithoutFillingTransparentDetails() {
        val alpha = plane { x, y ->
            when {
                x !in 8..68 || y !in 6..58 -> 0
                x in 33..43 && y in 26..39 -> 0
                x == 8 -> 112
                else -> 119 + 2 * x
            }
        }
        val tone = plane { x, _ -> x * 3 }
        val original = alpha.copyOf()
        val originalTone = tone.copyOf()
        val filled = SolidArtwork.coverage(alpha, width, height, tone)
        assertArrayEquals(original, alpha)
        assertArrayEquals(originalTone, tone)
        assertArrayEquals(SolidArtwork.coverage(alpha, width, height), filled)
        assertTrue(filled.at(8, 32) in 1..254)
        assertEquals(0, filled.at(37, 32))
        assertTrue(alpha.indices.all { alpha[it].toInt() != 0 || filled[it].toInt() == 0 })
        for (x in 10..67) assertEquals(255, filled.at(x, 20))
    }

    @Test fun enclosedLettersUseThePlateAndDetachedStrokesStayInkInBothPolarities() {
        val alpha = plane { x, y -> if ((x in 6..49 || x in 54..70) && y in 6..58) 255 else 0 }
        for (body in listOf(0, 255)) {
            val tone = plane { x, y -> if (x in 21..33 && y in 18..45 || x > 50) 255 - body else body }
            val filled = SolidArtwork.coverage(alpha, width, height, tone)
            assertEquals(255, filled.at(15, 30))
            assertEquals(0, filled.at(27, 30))
            assertEquals(0, filled.at(52, 30))
            assertEquals(255, filled.at(60, 30))
        }
    }

    @Test fun adjacentPartsKeepTheirSilhouettesAndASmallInteriorGap() {
        val alpha = plane { x, y -> if (x in 6..70 && y in 7..57) 255 else 0 }
        for (vertical in listOf(true, false)) {
            val tone = plane { x, y -> if (if (vertical) x < 38 else y < 32) 20 else 222 }
            val filled = SolidArtwork.coverage(alpha, width, height, tone)
            val span = if (vertical) (6..70).map { filled.at(it, 32) } else (7..57).map { filled.at(38, it) }
            assertEquals(255, span.first())
            assertEquals(255, span.last())
            assertEquals(0, filled.at(38, 32))
            assertTrue(span.count { it == 0 } in 1..3)
        }
    }

    @Test fun fullBleedArtRecoversTheMarkWithoutSplittingASmoothGradient() {
        val alpha = plane { _, _ -> 255 }
        for (body in listOf(0, 255)) {
            val tone = plane { x, y -> if (x in 28..48 && y in 21..43) 255 - body else body }
            val filled = SolidArtwork.coverage(alpha, width, height, tone)
            assertEquals(0, filled.at(10, 20))
            assertEquals(255, filled.at(37, 32))
        }
        val smooth = plane { _, y -> 3 * y }
        assertArrayEquals(alpha, SolidArtwork.coverage(alpha, width, height, smooth))
    }

    @Test fun secondaryStrokesSurviveAlongsideOpaqueArtworkWithoutFillingShadows() {
        val alpha = plane { x, y ->
            when {
                x in 6..28 && y in 8..56 -> 255
                x in 45..51 && y in 12..54 -> 102
                x in 38..58 && y in 12..16 -> 121
                x in 42..60 && y in 15..58 -> 30
                else -> 0
            }
        }
        val filled = SolidArtwork.coverage(alpha, width, height)
        assertEquals(255, filled.at(12, 32))
        assertEquals(255, filled.at(48, 32))
        assertEquals(255, filled.at(56, 14))
        assertEquals(0, filled.at(56, 32))
        assertEquals(0, filled.at(35, 32))
    }

    @Test fun localContrastRetainsFineLinesOnBrightArtworkAtDifferentScalesAndInsets() {
        for (scale in 1..3) for (inset in listOf(2, 18)) {
            val size = (56 + 2 * inset) * scale
            val alpha = ByteArray(size * size)
            val tone = ByteArray(alpha.size)
            for (i in alpha.indices) {
                val x = (i % size) / scale - inset
                val y = (i / size) / scale - inset
                if (x !in 0..55 || y !in 0..55) continue
                alpha[i] = -1
                // One stroke is much lighter than the global split but darker than its neighbors.
                tone[i] = when {
                    x == 31 -> 194
                    x % 6 == 1 -> 16 + 2 * y
                    else -> 240
                }.toByte()
            }
            val filled = SolidArtwork.coverage(alpha, size, size, tone)
            fun sample(x: Int) = filled[((inset + 28) * size + inset + x) * scale].toInt() and 255
            assertEquals(255, sample(13))
            assertEquals(255, sample(31))
            assertEquals(0, sample(30))
            assertEquals(0, sample(32))
            assertEquals(0, sample(-1))
        }
    }

    @Test fun transparentPixelsCannotLeaveADottedRimAroundAnIllustration() {
        val alpha = plane { x, y -> if (x in 10..65 && y in 4..59) 255 else 0 }
        fun tones(outside: Int) = plane { x, y ->
            when {
                alpha.at(x, y) == 0 -> outside
                x in 14..61 && x % 4 == 0 && y in 8..55 -> 18 + 2 * y
                else -> 255
            }
        }
        val filled = SolidArtwork.coverage(alpha, width, height, tones(0))
        assertArrayEquals(filled, SolidArtwork.coverage(alpha, width, height, tones(255)))
        assertEquals(0, filled.at(10, 4))
        assertEquals(0, filled.at(65, 59))
        assertEquals(255, filled.at(20, 32))
    }

    @Test fun antialiasingAroundADetachedStrokeDoesNotMakeItAnEnclosedLetter() {
        val alpha = plane { x, y -> if ((x in 6..44 || x in 54..65) && y in 6..58) 255 else 0 }
        val tone = plane { x, y -> if (x in 55..64 && y in 7..57) 0 else 180 }
        val result = SolidArtwork.coverage(alpha, width, height, tone)
        assertEquals(255, result.at(24, 30))
        assertEquals(0, result.at(49, 30))
        assertEquals(255, result.at(60, 30))
    }

    @Test fun emptyFaintAndNarrowMasksRemainValid() {
        val empty = plane { _, _ -> 0 }
        assertArrayEquals(empty, SolidArtwork.coverage(empty, width, height, empty))
        assertArrayEquals(byteArrayOf(-1), SolidArtwork.coverage(byteArrayOf(7), 1, 1))
        val faint = plane { x, _ -> if (x == 15) 62 else 0 }
        val filled = SolidArtwork.coverage(faint, width, height)
        assertEquals(255, filled.at(15, 40))
        assertEquals(0, filled.at(16, 40))
        assertThrows(IllegalArgumentException::class.java) { SolidArtwork.coverage(empty, height, height) }
        assertThrows(IllegalArgumentException::class.java) { SolidArtwork.coverage(empty, width, height, byteArrayOf()) }
    }
}
