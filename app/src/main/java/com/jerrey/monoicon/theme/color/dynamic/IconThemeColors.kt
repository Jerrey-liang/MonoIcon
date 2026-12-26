package com.jerrey.monoicon.theme.color.dynamic

/**
 * Paired icon theme colors.
 *
 * @param foreground  Monochrome icon tint (themed_icon_color).
 * @param background  AdaptiveIconDrawable background fill (themed_icon_background_color).
 * @param palette     Full Monet tonal palette for advanced rendering.
 */
data class IconThemeColors(
    val foreground: Int,
    val background: Int,
    val palette: MonetPalette,
)
