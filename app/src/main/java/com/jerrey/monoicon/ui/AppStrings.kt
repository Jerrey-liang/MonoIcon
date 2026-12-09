package com.jerrey.monoicon.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * UI language (Phase 13).
 *
 * The selected value is persisted by [com.jerrey.monoicon.config.ConfigManager]
 * and applied to the Activity's configuration in `MainActivity.attachBaseContext`
 * (see [com.jerrey.monoicon.ui.wrapLocale]).
 */
enum class AppLanguage(val id: String) {
    SYSTEM("system"),
    CHINESE("zh"),
    ENGLISH("en"),
    JAPANESE("ja");

    companion object {
        fun fromId(id: String?): AppLanguage =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/**
 * All user-visible strings of the settings UI, in one place so the language
 * switch can swap them without touching the screens.
 */
data class AppStrings(
    val overview: String,
    val moduleSettings: String,
    val iconStyle: String,
    val runtimeDiagnostics: String,
    val active: String,
    val inactive: String,
    val scopeAppLauncher: String,
    val scopeAppSystemUi: String,
    val logs: String,
    val about: String,
    val masterSwitch: String,
    val masterSwitchSummary: String,
    val language: String,
    val languageSummary: String,
    val languageSystem: String,
    val languageChinese: String,
    val languageEnglish: String,
    val languageJapanese: String,
    val lawnicons: String,
    val lawniconsSummary: String,
    val lawniconsApps: String,
    val lawniconsAppsSummary: String,
    val lawniconsAppsHint: String,
    val lawniconsAppsLoading: String,
    val lawniconsAppsEmpty: String,
    val lawniconsAppsError: String,
    val lawniconsPreview: String,
    val monoiconPreview: String,
    val retry: String,
    val circleIcons: String,
    val circleIconsSummary: String,
    val iconRoundness: String,
    val iconRoundnessSummary: String,
    val iconSize: String,
    val iconSizeSummary: String,
    val iconBorderSize: String,
    val iconBorderSizeSummary: String,
    val iconNoBorder: String,
    val iconDefaultBorder: String,
    val iconSystemShape: String,
    val iconCircleShape: String,
    val iconMonoiconSize: String,
    val iconSystemSize: String,
    val iconPreview: String,
    val iconPreviewLoading: String,
    val iconPreviewError: String,
    val iconPreviewEmpty: String,
    val iconPreviewUnavailable: String,
    val iconPreviewWallpaperThumbnail: String,
    val iconPreviewLawniconsSample: String,
    val colorVariant: String,
    val colorVariantSummary: String,
    val colorVariants: List<String>,
    val colorEngine: String,
    val colorEngine2025: String,
    val colorEngine2025Summary: String,
    val colorEngineMaterial3: String,
    val colorEngineMaterial3Summary: String,
    val colorEngineAndroidWallpaper: String,
    val colorEngineAndroidWallpaperSummary: String,
    val colorEngineRootRequired: String,
    val variantDefaultHint: String,
    val scopeRestart: String,
    val restartLauncherAndSystemUi: String,
    val restart: String,
    val restarting: String,
    val restartDone: String,
    val restartFailed: String,
    val restartHint: String,
    val logsTitle: String,
    val logsEmpty: String,
    val logsExport: String,
    val logsExportSummary: String,
    val logsExportDone: String,
    val logsExportFailed: String,
    val aboutBody: String,
    val aboutScope: String,
    val aboutVersion: String,
    val aboutRepo: String,
    val back: String,
)

internal val ZH = AppStrings(
    overview = "主页",
    moduleSettings = "模块设置",
    iconStyle = "图标样式",
    runtimeDiagnostics = "运行诊断",
    active = "已激活",
    inactive = "未激活",
    scopeAppLauncher = "系统桌面",
    scopeAppSystemUi = "系统界面",
    logs = "日志",
    about = "关于",
    masterSwitch = "启用模块",
    masterSwitchSummary = "总开关：关闭后不再处理任何图标",
    language = "语言",
    languageSummary = "设置页面的显示语言",
    languageSystem = "跟随系统",
    languageChinese = "简体中文",
    languageEnglish = "English",
    languageJapanese = "日本語",
    lawnicons = "Lawnicons 图标优先",
    lawniconsSummary = "为已选择的应用优先使用内置 Lawnicons 图标",
    lawniconsApps = "应用图标定制",
    lawniconsAppsSummary = "单独设置图标风格、圆角、大小和白边",
    lawniconsAppsHint = "仅显示桌面应用及其原始图标。点击应用定制支持的图标风格和参数，各项可独立跟随默认或自定义。",
    lawniconsAppsLoading = "正在加载应用…",
    lawniconsAppsEmpty = "没有可设置的应用",
    lawniconsAppsError = "无法加载应用，请重试",
    lawniconsPreview = "Lawnicons 图标预览",
    monoiconPreview = "MonoIcon 图标预览",
    retry = "重试",
    circleIcons = "圆形图标（无需主题）",
    circleIconsSummary = "MIUI 图标与 MonoIcon 图标统一裁成圆形；修改后需重启桌面",
    iconRoundness = "图标圆角",
    iconRoundnessSummary = "从系统圆角矩形平滑调整为圆形",
    iconSize = "图标大小",
    iconSizeSummary = "从 AOSP大小调整至系统默认大小",
    iconBorderSize = "白边大小",
    iconBorderSizeSummary = "仅作用于 MonoIcon 生成图标；保持整体大小，缩小白边时等比放大内部图案",
    iconNoBorder = "无白边",
    iconDefaultBorder = "AOSP白边",
    iconSystemShape = "系统圆角",
    iconCircleShape = "圆形",
    iconMonoiconSize = "AOSP大小",
    iconSystemSize = "系统默认",
    iconPreview = "图标预览",
    iconPreviewLoading = "正在生成预览…",
    iconPreviewError = "无法生成图标预览",
    iconPreviewEmpty = "没有可用的图标示例",
    iconPreviewUnavailable = "暂时无法读取桌面壁纸，正在使用默认背景",
    iconPreviewWallpaperThumbnail = "无法获取动态壁纸画面，正在使用缩略图",
    iconPreviewLawniconsSample = "Lawnicons 示例",
    colorVariant = "配色风格",
    colorVariantSummary = "选择当前引擎使用的 Material You 配色风格",
    colorVariants = listOf("单色", "中性", "柔和色调（默认）", "鲜艳", "表现力", "忠实原色", "内容色彩", "彩虹", "缤纷水果"),
    colorEngine = "图标配色引擎",
    colorEngine2025 = "Material 2025（默认）",
    colorEngine2025Summary = "新版动态配色，默认选项",
    colorEngineMaterial3 = "Material 3（MD3）",
    colorEngineMaterial3Summary = "经典 Material You 动态配色",
    colorEngineAndroidWallpaper = "Android 壁纸取色",
    colorEngineAndroidWallpaperSummary = "用 Android 的壁纸取色算法计算种子色",
    colorEngineRootRequired = "仅在 MonoIcon 通过 Root 读取壁纸并计算颜色时可用",
    variantDefaultHint = "默认 Material You 风格",
    scopeRestart = "重启作用域",
    restartLauncherAndSystemUi = "重启桌面和系统界面",
    restart = "重启",
    restarting = "重启中…",
    restartDone = "已重启作用域",
    restartFailed = "重启失败：请授予 MonoIcon root 权限",
    restartHint = "配置已修改，请通过右上角电源菜单重启作用域以完全生效。",
    logsTitle = "运行日志",
    logsEmpty = "暂无日志",
    logsExport = "导出日志",
    logsExportSummary = "将完整日志保存为 .txt 文件（无需存储权限）",
    logsExportDone = "日志已导出",
    logsExportFailed = "导出失败，请重试",
    aboutBody = "MonoIcon 把 HyperOS 应用图标转换为单色 Material You 主题图标，并复用 AOSP 的遮罩与配色管线。",
    aboutScope = "作用域",
    aboutVersion = "版本",
    aboutRepo = "项目主页",
    back = "返回",
)

internal val EN = AppStrings(
    overview = "Home",
    moduleSettings = "Module settings",
    iconStyle = "Icon style",
    runtimeDiagnostics = "Diagnostics",
    active = "Active",
    inactive = "Inactive",
    scopeAppLauncher = "System launcher",
    scopeAppSystemUi = "System UI",
    logs = "Logs",
    about = "About",
    masterSwitch = "Enable module",
    masterSwitchSummary = "Master switch: when off no icon is processed",
    language = "Language",
    languageSummary = "Language used by the settings screen",
    languageSystem = "System default",
    languageChinese = "简体中文",
    languageEnglish = "English",
    languageJapanese = "日本語",
    lawnicons = "Prefer Lawnicons",
    lawniconsSummary = "Prefer the bundled Lawnicons glyphs for selected apps",
    lawniconsApps = "App icon customization",
    lawniconsAppsSummary = "Customize each app's style, roundness, size and border",
    lawniconsAppsHint = "This list shows desktop apps and their original icons. Open an app to customize its supported styles and settings independently.",
    lawniconsAppsLoading = "Loading apps…",
    lawniconsAppsEmpty = "No apps available",
    lawniconsAppsError = "Unable to load apps. Please try again.",
    lawniconsPreview = "Lawnicons icon preview",
    monoiconPreview = "MonoIcon icon preview",
    retry = "Retry",
    circleIcons = "Circular icons (no theme)",
    circleIconsSummary = "Shape every icon as a circle without an MTZ theme; restart the launcher to apply",
    iconRoundness = "Icon corners",
    iconRoundnessSummary = "Adjust from system rounded rectangles to circles",
    iconSize = "Icon size",
    iconSizeSummary = "Adjust from AOSP size to the system default",
    iconBorderSize = "White border size",
    iconBorderSizeSummary = "For MonoIcon generated icons only; keep the icon size fixed and enlarge artwork as the border shrinks",
    iconNoBorder = "No border",
    iconDefaultBorder = "AOSP white border",
    iconSystemShape = "System corners",
    iconCircleShape = "Circle",
    iconMonoiconSize = "AOSP size",
    iconSystemSize = "System default",
    iconPreview = "Icon preview",
    iconPreviewLoading = "Preparing preview…",
    iconPreviewError = "Could not render icon preview",
    iconPreviewEmpty = "No icon examples available",
    iconPreviewUnavailable = "The wallpaper image is unavailable. The preview uses the default background.",
    iconPreviewWallpaperThumbnail = "The live wallpaper frame is unavailable. The preview shows its thumbnail.",
    iconPreviewLawniconsSample = "Lawnicons example",
    colorVariant = "Colour style",
    colorVariantSummary = "Material You colour style used by the selected icon colour engine",
    colorVariants = listOf("Monochrome", "Neutral", "Tonal Spot (default)", "Vibrant", "Expressive", "Fidelity", "Content", "Rainbow", "Fruit Salad"),
    colorEngine = "Icon colour engine",
    colorEngine2025 = "Material 2025 (default)",
    colorEngine2025Summary = "Updated dynamic colours, selected by default",
    colorEngineMaterial3 = "Material 3 (MD3)",
    colorEngineMaterial3Summary = "Classic Material You dynamic colours",
    colorEngineAndroidWallpaper = "Android wallpaper colours",
    colorEngineAndroidWallpaperSummary = "Calculate seed colours with Android’s wallpaper algorithm",
    colorEngineRootRequired = "Available when MonoIcon calculates wallpaper colours with root access",
    variantDefaultHint = "Default Material You style",
    scopeRestart = "Restart scope",
    restartLauncherAndSystemUi = "Restart launcher and System UI",
    restart = "Restart",
    restarting = "Restarting…",
    restartDone = "Scope restarted",
    restartFailed = "Restart failed — grant MonoIcon root access",
    restartHint = "Configuration changed — use the top-right power menu to restart the scope and apply.",
    logsTitle = "Runtime logs",
    logsEmpty = "No logs yet",
    logsExport = "Export logs",
    logsExportSummary = "Save the full log as a .txt file (no storage permission needed)",
    logsExportDone = "Log exported",
    logsExportFailed = "Export failed — please try again",
    aboutBody = "MonoIcon turns HyperOS app icons into monochrome Material You themed icons, reusing the AOSP mask and colour pipeline.",
    aboutScope = "Scope",
    aboutVersion = "Version",
    aboutRepo = "Project page",
    back = "Back",
)

/**
 * Japanese strings. Starts as the English set so the app builds while the
 * translation is filled in field by field with `EN.copy(...)`.
 */
internal val JA: AppStrings = EN.copy()

/**
 * Strings for [language], resolving [AppLanguage.SYSTEM] to the given system
 * locale. Chinese wins over Japanese if a caller reports both.
 */
fun stringsFor(
    language: AppLanguage,
    systemIsChinese: Boolean,
    systemIsJapanese: Boolean = false,
): AppStrings = when (language) {
    AppLanguage.CHINESE -> ZH
    AppLanguage.ENGLISH -> EN
    AppLanguage.JAPANESE -> JA
    AppLanguage.SYSTEM -> when {
        systemIsChinese -> ZH
        systemIsJapanese -> JA
        else -> EN
    }
}

/** Language of a strings set, for screens that keep their own per-language tables. */
enum class UiLanguage { CHINESE, JAPANESE, ENGLISH }

/** Resolves which [UiLanguage] these strings are. Anything unrecognised is English. */
val AppStrings.uiLanguage: UiLanguage
    get() = when (this) {
        ZH -> UiLanguage.CHINESE
        JA -> UiLanguage.JAPANESE
        else -> UiLanguage.ENGLISH
    }

/** Current UI strings; provided by the app root and read by every screen. */
val LocalStrings = compositionLocalOf { ZH }
