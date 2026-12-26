package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.material2025.dynamiccolor.Variant

/** Maps persisted color variant IDs to Material schemes. */
object Material2025ColorEngine {

    /** Stable IDs used by the settings UI and remote preferences. */
    enum class VariantId(val id: String) {
        MONOCHROME("monochrome"),
        NEUTRAL("neutral"),
        TONAL_SPOT("tonal_spot"),
        VIBRANT("vibrant"),
        EXPRESSIVE("expressive"),
        FIDELITY("fidelity"),
        CONTENT("content"),
        RAINBOW("rainbow"),
        FRUIT_SALAD("fruit_salad");

        companion object {
            fun fromId(id: String?): VariantId = values().firstOrNull { it.id == id } ?: TONAL_SPOT
        }
    }

    fun variantFromId(id: String?): Variant = when (VariantId.fromId(id)) {
        VariantId.MONOCHROME -> Variant.MONOCHROME
        VariantId.NEUTRAL -> Variant.NEUTRAL
        VariantId.TONAL_SPOT -> Variant.TONAL_SPOT
        VariantId.VIBRANT -> Variant.VIBRANT
        VariantId.EXPRESSIVE -> Variant.EXPRESSIVE
        VariantId.FIDELITY -> Variant.FIDELITY
        VariantId.CONTENT -> Variant.CONTENT
        VariantId.RAINBOW -> Variant.RAINBOW
        VariantId.FRUIT_SALAD -> Variant.FRUIT_SALAD
    }
}
