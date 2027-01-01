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

    val title = text("取色来源", "Color source", "色の取得元")
    val seedColors = text("种子色", "Seed colors", "シード色")
    val seedUnavailable = text("无法取得壁纸颜色", "Wallpaper colors are unavailable", "壁紙の色を取得できません")
    val seedLoading = text("正在读取壁纸颜色…", "Loading wallpaper colors…", "壁紙の色を読み込んでいます…")
    val defaultSeed = text("默认种子色", "Default seed color", "デフォルトのシード色")
    val wallpaperPreview = text("壁纸预览", "Wallpaper preview", "壁紙プレビュー")
    val wallpaperPreviewLoading = text("正在加载壁纸预览…", "Loading wallpaper preview…", "壁紙プレビューを読み込んでいます…")
    val editColors = text("编辑配色", "Edit colors", "配色を編集")
    val customAndroidEngine = text(
        "自定义取色时，由 Material 2025 生成配色。",
        "Material 2025 generates the palette from your custom seed.",
        "カスタムカラーでは、選んだシード色から Material 2025 で配色を生成します。",
    )
    val seed = text("种子色", "Seed", "シード色")
    val light = text("浅色", "Light", "ライト")
    val dark = text("深色", "Dark", "ダーク")
    val foreground = text("前景", "Foreground", "前景")
    val background = text("背景", "Background", "背景")
    val brightness = text("亮度", "Brightness", "明るさ")
    val colorWheel = text("色相与饱和度", "Hue and saturation", "色相と彩度")
    val nextHue = text("增加色相", "Increase hue", "色相を上げる")
    val previousHue = text("减少色相", "Decrease hue", "色相を下げる")
    val moreSaturation = text("增加饱和度", "Increase saturation", "彩度を上げる")
    val lessSaturation = text("降低饱和度", "Decrease saturation", "彩度を下げる")
    val seedHint = text(
        "更换种子色会重置配色。点按前景或背景可单独调整。",
        "Changing the seed resets all colors. Tap a foreground or background to adjust it.",
        "シード色を変えると全色が再生成されます。前景や背景をタップすると個別に調整できます。",
    )
    val resetColor = text("恢复自动配色", "Use generated color", "自動配色に戻す")
    val save = text("保存", "Save", "保存")
    val cancel = text("取消", "Cancel", "キャンセル")

    fun modeName(mode: WallpaperColorMode): String = when (mode) {
        WallpaperColorMode.SYSTEM_FIRST -> text("系统优先", "System first", "システム優先")
        WallpaperColorMode.SYSTEM_ONLY -> text("仅系统取色", "System only", "システムのみ")
        WallpaperColorMode.ROOT_ONLY -> text("仅 Root 计算", "Root calculation only", "root 計算のみ")
        WallpaperColorMode.CUSTOM -> text("自定义取色", "Custom colors", "カスタムカラー")
    }

    fun modeSummary(mode: WallpaperColorMode): String = when (mode) {
        WallpaperColorMode.SYSTEM_FIRST -> text(
            "优先使用系统颜色。系统未提供时，通过 Root 从壁纸取色。",
            "Use Android’s wallpaper colors, with root access as a fallback.",
            "Android の壁紙の色を優先し、取得できない場合は root 権限で読み取ります。",
        )
        WallpaperColorMode.SYSTEM_ONLY -> text(
            "只使用系统提供的壁纸颜色。",
            "Use only the wallpaper colors provided by Android.",
            "Android が提供する壁紙の色のみを使用します。",
        )
        WallpaperColorMode.ROOT_ONLY -> text(
            "通过 Root 读取桌面壁纸并计算颜色。",
            "Read the wallpaper with root access to calculate colors.",
            "root 権限で壁紙を読み取り、色を計算します。",
        )
        WallpaperColorMode.CUSTOM -> text(
            "从取色盘选择种子色，再分别调整浅色和深色图标。",
            "Pick a seed color and fine-tune light and dark icons separately.",
            "カラーホイールでシード色を選び、ライトとダークのアイコンを個別に調整します。",
        )
    }
}

@Composable
internal fun rememberWallpaperColorSourceStrings(): WallpaperColorSourceStrings {
    val uiLanguage = LocalStrings.current.uiLanguage
    return remember(uiLanguage) { WallpaperColorSourceStrings(uiLanguage) }
}
