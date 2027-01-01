package com.jerrey.monoicon.theme.mask

import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkSeparationTest {
    private val size = 96
    private val white = -1
    private val black = 0xff000000.toInt()
    private val blue = 0xff0080e0.toInt()

    @Test fun eitherPolarityKeepsEnclosedHolesAndFineDetails() {
        for ((plate, ink) in listOf(white to black, blue to white)) {
            val source = image { x, y ->
                when {
                    x == 48 && y == 48 -> ink
                    x in 36..60 && y in 36..60 -> plate
                    x in 20..76 && y in 20..76 -> ink
                    else -> plate
                }
            }
            val before = source.copyOf()
            val actual = separate(source)
            assertArrayEquals(before, source)
            assertEquals(0, actual[0])
            assertEquals(ink, actual[22 * size + 22])
            assertEquals(0, actual[45 * size + 45])
            assertEquals(ink, actual[48 * size + 48])
        }
    }

    @Test fun roundedLegacyPlateInsideWidePaddingKeepsRealArtwork() {
        val source = image { x, y ->
            val radius = maxOf(abs(x - 48), abs(y - 48))
            when {
                radius <= 5 -> white
                radius <= 7 -> black
                radius <= 18 && abs(x - 48) + abs(y - 48) < 31 -> blue
                else -> 0x00ffffff
            }
        }
        val actual = separate(source)
        assertEquals(white, actual[48 * size + 48])
        assertEquals(black, actual[48 * size + 55])
        assertEquals(0, actual[48 * size + 60])
        assertEquals(0, actual.first())
        assertEquals(15 * 15, actual.count { it != 0 })
    }

    @Test fun diagonalPlateAndInteriorGradientKeepTheirOwnTonesAndSoftShadow() {
        val source = image { x, y ->
            val plate = 240 - x / 3 - y / 2
            when {
                x in 22..73 && y in 22..63 -> gray(12 + y)
                x in 22..73 && y in 64..69 -> gray(plate - 21)
                else -> gray(plate)
            }
        }
        val actual = separate(source)
        for (y in 22..63) assertEquals(gray(12 + y), actual[y * size + 48])
        assertTrue(actual[67 * size + 48] ushr 24 in 1..127)
        assertEquals(0, actual[74 * size + 48])
        assertEquals(0, actual.last())
    }

    @Test fun fourCornerColorGradientCanBeRemovedFromDisconnectedAreas() {
        val source = image { x, y ->
            val red = 125 + (x - 48) * (y - 48) / 22
            val green = 56 + y
            val plate = black or (red shl 16) or (green shl 8) or (80 + x)
            if (x in 22..72 && (y in 28..36 || y in 59..67)) white else plate
        }
        val actual = separate(source)
        assertEquals(51 * 18, actual.count { it == white })
        assertEquals(51 * 18, actual.count { it != 0 })
    }

    @Test fun equalLuminanceColorsStillSeparate() {
        // Rec. 709 maps both to 54 in eight bits.
        val red = 0xffff0000.toInt()
        val green = 0xff004c00.toInt()
        val actual = separate(image { x, y -> if (x in 20..74 && y in 20..74) green else red })
        assertEquals(green, actual[48 * size + 48])
        assertEquals(0, actual.first())
    }

    @Test fun antialiasingUsesInkColorAndFractionalCoverage() {
        val actual = separate(image { x, y ->
            when {
                y !in 20..74 -> white
                x in 24..71 -> black
                x == 23 -> gray(127)
                else -> white
            }
        })
        assertEquals(0x80000000.toInt(), actual[48 * size + 23])
        assertEquals(black, actual[48 * size + 24])
    }

    @Test fun oneCornerMayBeCoveredByTheSubject() {
        val actual = separate(image { x, y ->
            if (x > 16 && x + y in 85..103) white else blue
        })
        assertEquals(white, actual[size - 1])
        assertEquals(white, actual[48 * size + 48])
        assertEquals(0, actual.last())
    }

    @Test fun smallRasterAllowsSteeperStepsInTheSameSmoothGradient() {
        val side = 32
        val source = IntArray(side * side) {
            val x = it % side
            val y = it / side
            if (x in 11..18 && y in 11..18) white else black or (x * 8 shl 16) or (y * 8)
        }
        val actual = checkNotNull(ArtworkSeparation.extract(source, side, side))
        assertEquals(64, actual.count { it == white })
        assertEquals(64, actual.count { it != 0 })
    }

    @Test fun faintOuterKeylineDoesNotSurviveAsASecondPlate() {
        val actual = separate(image { x, y ->
            when {
                x == 0 || y == 0 || x == size - 1 || y == size - 1 -> gray(216)
                x in 30..65 && y in 24..70 -> black
                else -> white
            }
        })
        assertEquals(36 * 47, actual.count { it != 0 })
    }

    @Test fun transparentGlyphsCircularBadgesAndAlphaCutoutsRemainIntact() {
        val images = listOf(
            image { x, y -> if (x in 12..80 && y in 38..56) white else 0 },
            image { x, y ->
                when {
                    x in 35..60 && y in 35..60 -> black
                    (x - 48) * (x - 48) + (y - 48) * (y - 48) < 44 * 44 -> white
                    else -> 0
                }
            },
            image { x, y ->
                when {
                    x == 48 && y == 48 -> 0
                    x in 30..62 && y in 30..62 -> white
                    else -> blue
                }
            },
        )
        for (source in images) assertNull(ArtworkSeparation.extract(source, size, size))
    }

    @Test fun ambiguousGradientsWeakLogosTextureAndFullBleedPatternsFallBack() {
        val images = listOf(
            image { _, _ -> blue },
            image { x, y -> gray(200 - (x + y) / 2) },
            image { x, y -> if (x in 22..75 && y in 22..75) gray(235) else white },
            image { x, y -> if (x == 48 && y == 48) black else white },
            image { x, y -> if (x < y) black else white },
            image { x, y -> if (x == 0 || y == 0 || x == size - 1 || y == size - 1) black else white },
            image { x, y -> if (x in 32..62 && y in 32..62) white else gray(120 + 6 * ((x + y) % 2)) },
        )
        for (source in images) assertNull(ArtworkSeparation.extract(source, size, size))
    }

    @Test fun invalidOrTinyRastersCannotTriggerExtraction() {
        assertNull(ArtworkSeparation.extract(IntArray(9), 3, 3))
        assertNull(ArtworkSeparation.extract(IntArray(0), -1, 16))
        assertNull(ArtworkSeparation.extract(IntArray(2), 16, 16))
        assertNull(ArtworkSeparation.extract(IntArray(0), 65536, 65536))
    }

    @Test fun curvedSaturatedGradientKeepsWhiteLetteringAndItsHoles() {
        val source = image { x, y ->
            val plate = black or ((255 - 2 * abs(x - 48)) shl 16) or (2 * abs(y - 48))
            when {
                x in 25..46 && y in 32..60 -> plate
                x in 18..53 && y in 25..67 -> white
                x in 62..70 && y in 25..67 -> white
                else -> plate
            }
        }
        val actual = separate(source)
        for (i in actual.indices) assertEquals(if (source[i] == white) white else 0, actual[i])
    }

    @Test fun opaqueSilhouetteCanTouchTheFootOfAGradient() {
        val actual = separate(image { x, y ->
            if (x in 26..54 && y > 14 || y >= 87) black
            else blue or (abs(x - 48) * 2 shl 16)
        })
        assertEquals(black, actual.last())
        assertEquals(black, actual[15 * size + 26])
        assertEquals(0, actual[15 * size + 25])
    }

    @Test fun flatPlateCanBeRecognizedBehindAnEdgeToEdgeMotif() {
        val actual = separate(image { x, y ->
            when {
                x in 40..58 && y in 46..49 -> black
                x in 22..74 && y in 24..70 || y in 35..59 -> white
                else -> blue
            }
        })
        assertEquals(0, actual[0])
        assertEquals(white, actual[48 * size])
        assertEquals(black, actual[48 * size + 48])
    }

    @Test fun shadowAlongTwoSidesIsNotAnExtraFrame() {
        val actual = separate(image { x, y ->
            when {
                x == 95 || y == 95 -> gray(170)
                x in 21..74 && y in 36..63 -> black
                else -> white
            }
        })
        assertEquals(54 * 28, actual.count { it != 0 })
    }

    @Test fun twoThinEdgeShadowsCanOverlapAtOneCorner() {
        val actual = separate(image { x, y ->
            when {
                x == size - 1 && y == size - 1 -> gray(112)
                x == size - 1 || y == size - 1 -> gray(64)
                x in 24..71 && y in 24..71 -> white
                else -> black
            }
        })
        assertEquals(48 * 48, actual.count { it != 0 })
        assertEquals(0, actual.last())
    }

    @Test fun texturedInteriorAndWhiteEdgeStripsDoNotBecomeLettering() {
        for (strips in listOf(false, true)) {
            val result = ArtworkSeparation.extract(image { x, y ->
                when {
                    strips && (y < 18 || y >= 78) -> white
                    x in 22..60 && y in 24..63 -> white
                    !strips && x in 10..85 && y in 10..85 && (x + y) % 2 == 0 -> blue
                    else -> black or ((255 - 2 * abs(x - 48)) shl 16) or (2 * abs(y - 48))
                }
            }, size, size)
            assertNull(result)
        }
    }

    private fun gray(tone: Int) = black or (tone * 0x010101)

    private fun image(pixel: (Int, Int) -> Int) = IntArray(size * size) { pixel(it % size, it / size) }

    private fun separate(pixels: IntArray) = checkNotNull(ArtworkSeparation.extract(pixels, size, size))
}
