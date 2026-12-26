package com.jerrey.monoicon.theme

import android.graphics.drawable.Drawable
import com.jerrey.monoicon.mask.GenerateResult
import com.jerrey.monoicon.theme.color.PixelColorStrategy
import com.jerrey.monoicon.theme.color.ThemeColors
import com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy
import com.jerrey.monoicon.theme.mask.MaskStrategy

/** Combines the configured mask source chain with wallpaper-derived colors. */
object BuiltinThemes {

    private val pixelColor = PixelColorStrategy()

    /**
     * Unified AOSP monochrome mask strategy. Desktop and folder use
     * SEPARATE instances because [MaskStrategy.configureCache] bakes
     * the context label into each strategy's cache-key prefix — sharing one
     * instance across contexts would make desktop/folder cache entries
     * collide.
     */
    private val pixelMonoDesktopMask = AospMonochromeMaskStrategy()
    private val pixelMonoFolderMask = AospMonochromeMaskStrategy()

    /**
     * AOSP Default — matches AOSP android15-release's themed icon pipeline.
     *
     * Mask: the configured source chain, shared by desktop and folder previews.
     * Color: AOSP themed-icon tone mapping (primary 30/90, secondary 20).
     */
    val PIXEL_DEFAULT = ThemeDefinition(
        id = "pixel_default",
        desktopMask = pixelMonoDesktopMask,
        folderMask = pixelMonoFolderMask,
        color = pixelColor,
    )

    private class DefinitionTheme(private val def: ThemeDefinition) : IconTheme {

        override fun generateMask(
            drawable: Drawable,
            identity: String?,
            context: IconContext,
        ): GenerateResult {
            val strategy = when (context) {
                IconContext.CAPTURED_DESKTOP, IconContext.DESKTOP -> def.desktopMask
                IconContext.FOLDER_PREVIEW -> def.folderMask
            }
            val result = if (context == IconContext.CAPTURED_DESKTOP && strategy is AospMonochromeMaskStrategy) {
                strategy.generate(drawable, identity, packageDefault = null, captured = true)
            } else strategy.generate(drawable, identity)
            return result ?: GenerateResult(null, MaskStrategy.SOURCE_LUMINANCE, false, false)
        }

        override fun extractColors(): ThemeColors = def.color.extract()
    }

    /** Creates an [IconTheme] from a [ThemeDefinition]. */
    fun themeFor(definition: ThemeDefinition): IconTheme = DefinitionTheme(definition)
}
