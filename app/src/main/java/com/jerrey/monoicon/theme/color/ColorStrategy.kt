package com.jerrey.monoicon.theme.color

/**
 * Pixel Launcher icon color pair.
 *
 * @param foreground Glyph tint — Pixel's `themed_icon_color`.
 * @param background Background plate — Pixel's `themed_icon_background_color`
 *                   (alpha 0 = no plate, e.g. engine unavailable).
 */
data class ThemeColors(
    val foreground: Int,
    val background: Int,
) {
    companion object {
        /** Fallback when palette lookup fails. */
        val TRANSPARENT = ThemeColors(0, 0)
    }
}

/** The wallpaper palette applies to every icon, including unresolved folder entries. */
interface ColorStrategy {
    fun extract(): ThemeColors
}
