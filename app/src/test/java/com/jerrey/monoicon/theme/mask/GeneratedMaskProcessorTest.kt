package com.jerrey.monoicon.theme.mask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneratedMaskProcessorTest {
    @Test
    fun whiteAndOffWhiteArtworkStayOpaqueAgainstColoredSurroundings() {
        for (size in listOf(32, 63, 192)) {
            for (body in listOf(0xffffffff.toInt(), 0xfff2f1ef.toInt(), 0xffcccccc.toInt())) {
                val pixels = IntArray(size * size) { 0xff0080e0.toInt() }
                for (y in size / 4 until size * 3 / 4) {
                    for (x in size / 4 until size * 3 / 4) pixels[y * size + x] = body
                }
                val center = (size / 2) * size + size / 2
                pixels[center] = 0xff000000.toInt()
                assertTrue(GeneratedMaskProcessor.mapMultiToneInPlace(pixels))
                assertTrue(pixels.all { it ushr 24 == 255 })
                assertEquals(0, pixels[center] and 255)
                assertEquals(255, pixels[center + 1] and 255)
                assertTrue((pixels.first() and 255) in 1..254)
            }
        }
    }

    @Test
    fun tonalArtworkPreservesTransparentHolesAndPartialCoverage() {
        val pixels = intArrayOf(0xffffffff.toInt(), 0x00ffffff, 0xff000000.toInt(), 0x80808080.toInt())
        assertTrue(GeneratedMaskProcessor.mapMultiToneInPlace(pixels))
        assertEquals(0, pixels[1])
        assertEquals(128, pixels[3] ushr 24)
    }
}
