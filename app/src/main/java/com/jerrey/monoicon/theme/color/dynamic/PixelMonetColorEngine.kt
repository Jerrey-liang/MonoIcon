package com.jerrey.monoicon.theme.color.dynamic

import android.content.Context
import android.content.res.Configuration
import android.os.Looper
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.logging.LogcatLogger
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository

/** Runtime adapter shared by live icons and exported theme artwork. */
object PixelMonetColorEngine {
    private const val TAG = "MonoIcon.Monet"
    internal data class ResolvedIconColors(val request: IconColorRequest, val colors: IconThemeColors)
    @Volatile private var cachedIconColors: ResolvedIconColors? = null
    @Volatile private var launcherContext: Context? = null
    @Volatile private var lastLoggedColors: Long = Long.MIN_VALUE

    fun init(context: Context) {
        launcherContext = context.applicationContext ?: context
        WallpaperSourceRepository.init(context)
    }

    fun invalidate() {
        lastLoggedColors = Long.MIN_VALUE
        cachedIconColors = null
        WallpaperSourceRepository.invalidate()
    }

    fun getIconColors(): IconThemeColors = getResolvedIconColors().colors

    internal fun getResolvedIconColors(
        dark: Boolean? = null,
        awaitWallpaper: Boolean = true,
    ): ResolvedIconColors {
        val context = launcherContext
        val settings = ConfigManager.getWallpaperColorSettings()
        // Existing loader/publisher workers await retrieval; icon drawing and Compose never do.
        val wallpaper = if (awaitWallpaper && settings.mode != WallpaperColorMode.CUSTOM &&
            context != null && Looper.myLooper() != Looper.getMainLooper()) {
            WallpaperSourceRepository.refreshAndAwait(context)
        } else WallpaperSourceRepository.state.value
        return colorsForSnapshot(wallpaper, dark ?: context?.let(::isSystemDark) ?: false,
            settings.mode, ConfigManager.getVariantId(), settings.engine, settings.customColors)
    }

    internal fun colorsForSnapshot(
        wallpaper: WallpaperSnapshot,
        dark: Boolean,
        mode: WallpaperColorMode,
        variantId: String,
        engine: IconColorEngineId,
        customColors: CustomIconColors = CustomIconColors(),
    ): ResolvedIconColors {
        val custom = customColors.takeIf { mode == WallpaperColorMode.CUSTOM }
        val sourceColor = custom?.seed ?: wallpaper.seedColor(mode, engine)
        val request = IconColorRequest(sourceColor, dark, Material2025ColorEngine.variantFromId(variantId), engine, custom)
        val cached = cachedIconColors
        val result = if (cached?.request == request) cached else {
            val colors = custom?.resolve(dark, variantId, engine)
                ?: MaterialIconColorEngine.iconColorsForSource(sourceColor, dark, request.variant, engine)
            ResolvedIconColors(request, colors).also { cachedIconColors = it }
        }
        if (LogcatLogger.isDebugEnabled) {
            val source = when {
                custom != null -> "custom"
                mode != WallpaperColorMode.ROOT_ONLY && wallpaper.systemColor != null -> "wallpaper_manager"
                wallpaper.usesRootColors(mode) && wallpaper.seedColors(mode, engine).isNotEmpty() -> "root_wallpaper"
                else -> "default"
            }
            logColors(source, dark, variantId, engine, sourceColor, result.colors.foreground, result.colors.background)
        }
        return result
    }

    private fun logColors(source: String, dark: Boolean, variantId: String, engine: IconColorEngineId, sourceColor: Int, foreground: Int, background: Int) {
        val packed = (foreground.toLong() shl 32) xor (background.toLong() and 0xFFFFFFFFL)
        if (packed == lastLoggedColors) return
        lastLoggedColors = packed
        logd(TAG, "source=$source engine=${engine.id} spec=${engine.specVersion} variant=$variantId platform=Phone dark=$dark sourceColor=${format(sourceColor)} fg=${format(foreground)} bg=${format(background)}")
    }

    private fun isSystemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun format(color: Int): String = "0x${color.toUInt().toString(16).uppercase().padStart(8, '0')}"
}
