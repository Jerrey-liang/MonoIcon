package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.material2025.palettes.TonalPalette

/** Material tones sampled at fixed lightness levels. */
class TonePalette internal constructor(create: () -> TonalPalette) {
    private val colors by lazy {
        val palette = create()
        IntArray(LEVELS.size) { palette.tone(LEVELS[it]) }
    }

    val tones: IntArray get() = colors.copyOf()

    operator fun get(i: Int): Int = colors[i.coerceIn(0, LEVELS.lastIndex)]

    companion object {
        private val LEVELS = intArrayOf(0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 95, 99, 100)
    }
}
