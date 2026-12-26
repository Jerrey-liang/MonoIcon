package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.material2025.palettes.TonalPalette

/** Material tones sampled at fixed lightness levels. */
class TonePalette private constructor(private val colors: IntArray) {

    val tones: IntArray get() = colors.copyOf()

    operator fun get(i: Int): Int = colors[i.coerceIn(0, 12)]

    companion object {
        const val COUNT = 13

        /** Keep the selected Material specification's hue and chroma for every tone. */
        internal fun fromMaterialPalette(palette: TonalPalette): TonePalette {
            val tones = intArrayOf(0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 95, 99, 100)
            return TonePalette(IntArray(COUNT) { palette.tone(tones[it]) })
        }
    }
}
