package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.material2025.dynamiccolor.ColorSpec
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot

/** Stable IDs for the Root seed extraction and icon palette options. */
enum class IconColorEngineId(val id: String, val label: String, internal val specVersion: ColorSpec.SpecVersion) {
    MATERIAL_2025("material_2025", "Material 2025", ColorSpec.SpecVersion.SPEC_2025),
    MATERIAL_3("material_3", "Material 3 (MD3)", ColorSpec.SpecVersion.SPEC_2021),
    ANDROID_WALLPAPER("android_wallpaper", "Android wallpaper", ColorSpec.SpecVersion.SPEC_2025);

    internal fun forWallpaper(wallpaper: WallpaperSnapshot, mode: WallpaperColorMode): IconColorEngineId =
        if (wallpaper.usesRootColors(mode)) this else DEFAULT

    companion object {
        val DEFAULT = MATERIAL_2025

        fun fromId(id: String?): IconColorEngineId = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
