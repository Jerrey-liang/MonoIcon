package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.material2025.palettes.TonalPalette
import org.junit.Assert.assertEquals
import org.junit.Test

class LazyTonePaletteTest {
    @Test
    fun onlySamplesOnFirstReadAndKeepsItsOwnCopy() {
        var calls = 0
        val tones = TonePalette {
            calls++
            TonalPalette.fromInt(0xff2875ac.toInt())
        }
        assertEquals(0, calls)
        val first = tones[0]
        val copy = tones.tones
        assertEquals(13, copy.size)
        copy[0] = first.inv()
        assertEquals(first, tones[0])
        assertEquals(1, calls)
    }
}
