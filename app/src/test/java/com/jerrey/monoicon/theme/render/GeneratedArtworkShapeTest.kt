package com.jerrey.monoicon.theme.render

import org.junit.Assert.*
import org.junit.Test

class GeneratedArtworkShapeTest {
    @Test fun zeroRetainsAllSourceCoverageAndEmptyMasksAreIgnored() {
        val alpha = rectangle(80, 60, 10, 5, 70, 55)
        val shape = requireNotNull(GeneratedArtworkShape.fromAlpha(alpha, 80, 60))
        assertArrayEquals(alpha, shape.roundedAlpha(0f))
        assertArrayEquals(alpha, shape.roundedAlpha(Float.NaN))
        assertNull(GeneratedArtworkShape.fromAlpha(ByteArray(80 * 60), 80, 60))
    }

    @Test fun circleUsesArtworkBoundsRatherThanBitmapPadding() {
        val source = rectangle(120, 100, 30, 20, 90, 80)
        val original = source.copyOf()
        val rounded = requireNotNull(GeneratedArtworkShape.fromAlpha(source, 120, 100)).roundedAlpha(0.5f)
        assertEquals(0, rounded[20 * 120 + 30].toInt() and 255)
        assertEquals(255, rounded[20 * 120 + 60].toInt() and 255)
        assertEquals(255, rounded[50 * 120 + 30].toInt() and 255)
        assertEquals(255, rounded[50 * 120 + 60].toInt() and 255)
        assertArrayEquals(original, source)
        val occupied = rounded.count { it.toInt() and 255 > 0 }
        assertTrue("circle area excludes the square corners", occupied in 2750..3000)
    }

    @Test fun eachPercentContinuouslyRemovesCornersWithAntialiasedEdges() {
        val source = rectangle(120, 120, 10, 10, 110, 110)
        val shape = requireNotNull(GeneratedArtworkShape.fromAlpha(source, 120, 120))
        var previous = shape.roundedAlpha(0f)
        val totals = mutableSetOf<Long>()
        for (percent in 1..100) {
            val next = shape.roundedAlpha(percent / 200f)
            for (i in next.indices) assertTrue("coverage cannot grow with roundness",
                (next[i].toInt() and 255) <= (previous[i].toInt() and 255))
            totals += next.sumOf { (it.toInt() and 255).toLong() }
            previous = next
        }
        assertTrue("slider retains intermediate shapes", totals.size > 90)
        assertTrue("rounded outline is antialiased", previous.any { (it.toInt() and 255) in 1..254 })
    }

    @Test fun rectangularArtworkEndsInACapsuleAndRetainsHolesAndPartialAlpha() {
        val source = rectangle(140, 100, 10, 20, 130, 80)
        source[50 * 140 + 70] = 0
        source[50 * 140 + 71] = 100
        val result = requireNotNull(GeneratedArtworkShape.fromAlpha(source, 140, 100)).roundedAlpha(0.5f)
        assertEquals(0, result[20 * 140 + 10].toInt() and 255)
        assertEquals(255, result[20 * 140 + 70].toInt() and 255)
        assertEquals(255, result[50 * 140 + 10].toInt() and 255)
        assertEquals(0, result[50 * 140 + 70].toInt() and 255)
        assertEquals(100, result[50 * 140 + 71].toInt() and 255)
    }

    @Test fun calculatorBarsRoundAtTheirOwnEndsWithoutShorteningOrClosingTheGap() {
        val source = ByteArray(120 * 100)
        for (top in listOf(10, 70)) for (y in top until top + 20) {
            source.fill(255.toByte(), y * 120 + 10, y * 120 + 110)
        }
        val shape = requireNotNull(GeneratedArtworkShape.fromAlpha(source, 120, 100))
        val rounded = shape.roundedAlpha(0.5f)
        for (top in listOf(10, 70)) {
            for (x in listOf(10, 109)) {
                assertEquals(255, rounded[(top + 10) * 120 + x].toInt() and 255)
                assertEquals(0, rounded[top * 120 + x].toInt())
                assertEquals(0, rounded[(top + 19) * 120 + x].toInt())
            }
        }
        assertTrue(rounded.sliceArray(30 * 120 until 70 * 120).all { it.toInt() == 0 })
        assertArrayEquals(source, shape.roundedAlpha(0f))
    }

    @Test fun preservesDiagonalStrokesAndSmallDetachedMarksAtEveryRadius() {
        val side = 81
        val source = ByteArray(side * side)
        for (y in 0 until side) {
            val x = side - 1 - y
            source[y * side + x] = 255.toByte()
            if (x > 0) source[y * side + x - 1] = 96
        }
        source[0] = 127
        source[source.lastIndex] = 24
        val shape = requireNotNull(GeneratedArtworkShape.fromAlpha(source, side, side))
        for (percent in 0..100) {
            assertArrayEquals(source, shape.roundedAlpha(percent / 200f))
        }
    }

    @Test fun preRoundedBarsCanBecomeRounderWithoutMovingTheirEdges() {
        val source = ByteArray(100 * 80)
        for (top in listOf(0, 56)) for (row in 0 until 24) {
            val start = (top + row) * 100
            val inset = maxOf(0, 2 - minOf(row, 23 - row))
            source.fill(255.toByte(), start + inset, start + 100 - inset)
        }
        val shape = requireNotNull(GeneratedArtworkShape.fromAlpha(source, 100, 80))
        val half = shape.roundedAlpha(0.25f)
        val full = shape.roundedAlpha(0.5f)
        assertTrue((half[3].toInt() and 255) > (full[3].toInt() and 255))
        for (x in listOf(0, 99)) for (y in listOf(12, 68)) {
            assertEquals(255, full[y * 100 + x].toInt() and 255)
        }
    }

    @Test fun faintShadowDoesNotTurnSeparateMarksIntoASolidTile() {
        val source = ByteArray(80 * 80) { 6 }
        for (i in 0 until 80) source[i * 80 + i] = 255.toByte()
        val shape = requireNotNull(GeneratedArtworkShape.fromAlpha(source, 80, 80))
        assertArrayEquals(source, shape.roundedAlpha(0.5f))
    }

    @Test fun roundingAFrameKeepsItsSidesConnectedAndItsCenterTransparent() {
        val source = rectangle(100, 100, 10, 10, 90, 90)
        for (y in 18 until 82) source.fill(0, y * 100 + 18, y * 100 + 82)
        val rounded = requireNotNull(GeneratedArtworkShape.fromAlpha(source, 100, 100)).roundedAlpha(0.5f)
        assertEquals(0, rounded[10 * 100 + 10].toInt())
        for (i in 14..85) for (edge in listOf(14, 85)) {
            assertEquals(255, rounded[edge * 100 + i].toInt() and 255)
            assertEquals(255, rounded[i * 100 + edge].toInt() and 255)
        }
        for (y in 18 until 82) for (x in 18 until 82) assertEquals(0, rounded[y * 100 + x].toInt())
    }

    @Test fun roundedArtworkStillFitsOuterPlateAtAllBorderValues() {
        val source = rectangle(100, 100, 10, 10, 90, 90)
        val shape = requireNotNull(GeneratedArtworkShape.fromAlpha(source, 100, 100))
        for (artworkPercent in listOf(0, 25, 50, 75, 100)) {
            val alpha = shape.roundedAlpha(artworkPercent / 200f)
            val border = requireNotNull(GeneratedIconBorder.fromAlpha(alpha, 100, 100))
            for ((width, height) in listOf(200f to 200f, 320f to 160f, 160f to 320f)) {
                for (roundness in listOf(0, 50, 100)) for (ratio in listOf(0f, 0.5f, 1f)) {
                    val radius = minOf(width, height) * (0.25f + roundness / 400f)
                    val scale = border.glyphScale(width, height, radius, ratio) * minOf(width, height) / 100f
                    for (y in 0 until 100) for (x in 0 until 100) {
                        if (alpha[y * 100 + x].toInt() and 255 == 0) continue
                        for (edgeX in x..x + 1) for (edgeY in y..y + 1) {
                            val dx = maxOf(kotlin.math.abs((edgeX - 50f) * scale) - (width / 2f - radius), 0f)
                            val dy = maxOf(kotlin.math.abs((edgeY - 50f) * scale) - (height / 2f - radius), 0f)
                            assertTrue("rounded pattern remains in outer plate", dx * dx + dy * dy <= radius * radius + 0.02f)
                        }
                    }
                }
            }
        }
    }

    private fun rectangle(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int) =
        ByteArray(width * height) { index ->
            if (index % width in left until right && index / width in top until bottom) 255.toByte() else 0
        }
}
