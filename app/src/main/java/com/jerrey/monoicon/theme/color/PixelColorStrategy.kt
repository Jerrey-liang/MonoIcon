package com.jerrey.monoicon.theme.color

import android.graphics.drawable.Drawable
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.theme.render.LauncherPaletteSnapshot

/** Use the same published palette as draw(), with the original engine for other processes and cold start. */
class PixelColorStrategy : ColorStrategy {

    override fun extract(drawable: Drawable, identity: String): ThemeColors {
        val colors = LauncherPaletteSnapshot.currentOrNull() ?: PixelMonetColorEngine.getIconColors()
        return ThemeColors(foreground = colors.foreground, background = colors.background)
    }
}
