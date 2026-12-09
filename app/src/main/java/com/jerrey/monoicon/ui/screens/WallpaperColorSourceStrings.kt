package com.jerrey.monoicon.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.UiLanguage
import com.jerrey.monoicon.ui.uiLanguage

internal class WallpaperColorSourceStrings(private val uiLanguage: UiLanguage) {
    private fun text(zh: String, en: String, ja: String) = when (uiLanguage) {
        UiLanguage.CHINESE -> zh
        UiLanguage.JAPANESE -> ja
        UiLanguage.ENGLISH -> en
    }

    val title = text("取色来源", "Wallpaper color source", "壁紙の色の取得元")
    val seedColors = text("种子色", "Seed colors", "シード色")
    val seedUnavailable = text("无法取得壁纸颜色", "Wallpaper colors are unavailable", "壁紙の色を取得できません")
    val seedLoading = text("正在读取壁纸颜色…", "Loading wallpaper colors…", "壁紙の色を読み込んでいます…")
    val defaultSeed = text("默认种子色", "Default seed color", "デフォルトのシード色")
    val wallpaperPreview = text("壁纸预览", "Wallpaper preview", "壁紙プレビュー")
    val wallpaperPreviewLoading = text("正在加载壁纸预览…", "Loading wallpaper preview…", "壁紙プレビューを読み込んでいます…")

    fun modeName(mode: WallpaperColorMode): String = when (mode) {
        WallpaperColorMode.SYSTEM_FIRST -> text("系统优先", "System first", "システム優先")
        WallpaperColorMode.SYSTEM_ONLY -> text("仅系统取色", "System only", "システムのみ")
        WallpaperColorMode.ROOT_ONLY -> text("仅 Root 计算", "Root calculation only", "root 計算のみ")
    }

    fun modeSummary(mode: WallpaperColorMode): String = when (mode) {
        WallpaperColorMode.SYSTEM_FIRST -> text(
            "优先使用系统提供的壁纸颜色。系统未提供时，由 MonoIcon 读取壁纸并计算颜色，需要 Root 权限。",
            "Use Android’s wallpaper colors when available. Otherwise, MonoIcon reads the wallpaper with root access and calculates its colors.",
            "利用可能な場合は Android の壁紙の色を使用します。利用できない場合は、MonoIcon が root 権限で壁紙を読み取り、その色を計算します。",
        )
        WallpaperColorMode.SYSTEM_ONLY -> text(
            "只使用系统提供的壁纸颜色。",
            "Use only the wallpaper colors provided by Android.",
            "Android が提供する壁紙の色のみを使用します。",
        )
        WallpaperColorMode.ROOT_ONLY -> text(
            "由 MonoIcon 读取壁纸并计算颜色，需要 Root 权限。",
            "Use root access to read the wallpaper and calculate its colors in MonoIcon.",
            "MonoIcon が root 権限で壁紙を読み取り、その色を計算して使用します。",
        )
    }
}

@Composable
internal fun rememberWallpaperColorSourceStrings(): WallpaperColorSourceStrings {
    val uiLanguage = LocalStrings.current.uiLanguage
    return remember(uiLanguage) { WallpaperColorSourceStrings(uiLanguage) }
}
