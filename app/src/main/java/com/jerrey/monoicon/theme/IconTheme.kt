package com.jerrey.monoicon.theme

import android.graphics.drawable.Drawable
import com.jerrey.monoicon.mask.GenerateResult
import com.jerrey.monoicon.theme.color.ThemeColors
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.render.IconRenderResult

/** Generates a mask and a wallpaper color pair for each launcher icon. */
interface IconTheme {

    /** A missing identity disables component caching for folder previews. */
    fun generateMask(
        drawable: Drawable,
        identity: String?,
        context: IconContext,
    ): GenerateResult

    fun extractColors(): ThemeColors

    fun generateIcon(
        drawable: Drawable,
        identity: String?,
        context: IconContext,
    ): IconRenderResult {
        return try {
            val maskResult = generateMask(drawable, identity, context)
            val colors = try {
                extractColors()
            } catch (_: Throwable) {
                ThemeColors.TRANSPARENT
            }
            IconRenderResult(maskResult, colors.foreground, colors.background)
        } catch (_: Throwable) {
            // A missing mask lets the hook keep the original drawable.
            IconRenderResult(GenerateResult(null, MaskStrategy.SOURCE_LUMINANCE, false, false), 0, 0)
        }
    }
}
