package com.jerrey.monoicon.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.ui.AppLanguage
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.stringsFor

internal class WallpaperColorSourceStrings(private val chinese: Boolean) {
    private fun text(zh: String, en: String) = if (chinese) zh else en

    val title = text("取色来源", "Wallpaper color source")
    val seedColors = text("种子色", "Seed colors")
    val seedUnavailable = text("无法取得壁纸颜色", "Wallpaper colors are unavailable")
    val seedLoading = text("正在读取壁纸颜色…", "Loading wallpaper colors…")
    val defaultSeed = text("默认种子色", "Default seed color")
    val wallpaperPreview = text("壁纸预览", "Wallpaper preview")
    val wallpaperPreviewLoading = text("正在加载壁纸预览…", "Loading wallpaper preview…")

    fun modeName(mode: WallpaperColorMode): String = when (mode) {
        WallpaperColorMode.SYSTEM_FIRST -> text("系统优先", "System first")
        WallpaperColorMode.SYSTEM_ONLY -> text("仅系统取色", "System only")
        WallpaperColorMode.ROOT_ONLY -> text("仅 Root 计算", "Root calculation only")
    }

    fun modeSummary(mode: WallpaperColorMode): String = when (mode) {
        WallpaperColorMode.SYSTEM_FIRST -> text(
            "优先使用系统提供的壁纸颜色。系统未提供时，由 MonoIcon 读取壁纸并计算颜色，需要 Root 权限。",
            "Use Android’s wallpaper colors when available. Otherwise, MonoIcon reads the wallpaper with root access and calculates its colors.",
        )
        WallpaperColorMode.SYSTEM_ONLY -> text(
            "只使用系统提供的壁纸颜色。",
            "Use only the wallpaper colors provided by Android.",
        )
        WallpaperColorMode.ROOT_ONLY -> text(
            "由 MonoIcon 读取壁纸并计算颜色，需要 Root 权限。",
            "Use root access to read the wallpaper and calculate its colors in MonoIcon.",
        )
    }
}

@Composable
internal fun rememberWallpaperColorSourceStrings(): WallpaperColorSourceStrings {
    val chinese = LocalStrings.current == stringsFor(AppLanguage.CHINESE, false)
    return remember(chinese) { WallpaperColorSourceStrings(chinese) }
}
