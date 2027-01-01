package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.theme.wallpaper.WallpaperImagePolicy

/** An unset role follows the selected engine, even after a variant or appearance change. */
data class CustomIconColors(
    val seed: Int = WallpaperImagePolicy.STABLE_FALLBACK_COLOR,
    val lightForeground: Int? = null,
    val lightBackground: Int? = null,
    val darkForeground: Int? = null,
    val darkBackground: Int? = null,
) {
    fun resolve(dark: Boolean, variantId: String, engine: IconColorEngineId): IconThemeColors {
        val generated = MaterialIconColorEngine.iconColorsForSource(
            seed or OPAQUE, dark, Material2025ColorEngine.variantFromId(variantId), engine,
        )
        val foreground = if (dark) darkForeground else lightForeground
        val background = if (dark) darkBackground else lightBackground
        if (foreground == null && background == null) return generated
        return generated.copy(
            foreground = foreground?.or(OPAQUE) ?: generated.foreground,
            background = background?.or(OPAQUE) ?: generated.background,
        )
    }

    // Keep seed and all four roles together in both the local and libxposed stores.
    fun encode(): String = listOf(seed, lightForeground, lightBackground, darkForeground, darkBackground)
        .joinToString(",") { color -> color?.let { (it and 0xffffff).toString(16).padStart(6, '0') } ?: "-" }

    companion object {
        private const val OPAQUE = -0x1000000

        fun decode(value: String?): CustomIconColors {
            if (value.isNullOrEmpty() || value.length > 34) return CustomIconColors()
            val parts = value.split(',')
            if (parts.size != 5) return CustomIconColors()
            fun color(index: Int): Int? = parts[index]
                .takeIf { it.length == 6 && it.all { digit -> digit.digitToIntOrNull(16) != null } }
                ?.toIntOrNull(16)?.or(OPAQUE)
            return CustomIconColors(color(0) ?: return CustomIconColors(), color(1), color(2), color(3), color(4))
        }
    }
}
