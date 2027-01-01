package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.material2025.dynamiccolor.ColorSpecs
import com.jerrey.monoicon.material2025.dynamiccolor.DynamicScheme
import com.jerrey.monoicon.material2025.dynamiccolor.Variant
import com.jerrey.monoicon.material2025.hct.Hct

/** All inputs that affect a generated icon pair, including its color specification. */
internal data class IconColorRequest(
    val sourceColor: Int,
    val dark: Boolean,
    val variant: Variant,
    val engine: IconColorEngineId,
    val customColors: CustomIconColors? = null,
)

/** Shared Google Material Color Utilities adapter; no Android resources or preferences. */
object MaterialIconColorEngine {
    fun iconColorsForSource(
        sourceColor: Int,
        dark: Boolean,
        variant: Variant = Variant.TONAL_SPOT,
        engine: IconColorEngineId = IconColorEngineId.DEFAULT,
    ): IconThemeColors {
        val spec = ColorSpecs.get(engine.specVersion)
        val seed = Hct.fromInt(sourceColor)
        val platform = DynamicScheme.Platform.PHONE
        val primary = spec.getPrimaryPalette(variant, seed, dark, platform, 0.0)
        val secondary = if (dark) spec.getSecondaryPalette(variant, seed, true, platform, 0.0) else null

        // The launcher needs just two tones. Full palettes are sampled only on demand.
        return IconThemeColors(
            foreground = primary.tone(if (dark) 80 else 30),
            background = secondary?.tone(20) ?: primary.tone(90),
            palette = MonetPalette(
                accent1 = TonePalette { primary },
                accent2 = TonePalette { secondary ?: spec.getSecondaryPalette(variant, seed, dark, platform, 0.0) },
                accent3 = TonePalette { spec.getTertiaryPalette(variant, seed, dark, platform, 0.0) },
                neutral1 = TonePalette { spec.getNeutralPalette(variant, seed, dark, platform, 0.0) },
                neutral2 = TonePalette { spec.getNeutralVariantPalette(variant, seed, dark, platform, 0.0) },
            ),
        )
    }
}
