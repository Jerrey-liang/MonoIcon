package com.jerrey.monoicon.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceGroup
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.UiLanguage
import com.jerrey.monoicon.ui.uiLanguage

/** Labels shared by the global and per-application icon controls. */
internal class IconPreferencesStrings(private val uiLanguage: UiLanguage) {
    private fun text(zh: String, en: String, ja: String) = when (uiLanguage) {
        UiLanguage.CHINESE -> zh
        UiLanguage.JAPANESE -> ja
        UiLanguage.ENGLISH -> en
    }
    val sourcePriority = text("图标来源优先级", "Icon source priority", "アイコンの優先順位")
    fun sourceGroupName(group: IconSourceGroup) = when (group) {
        IconSourceGroup.OTHER -> text("其他应用", "Other apps", "その他のアプリ")
        IconSourceGroup.MAINLAND -> text("中国大陆应用", "Mainland China", "中国本土のアプリ")
        IconSourceGroup.GAME -> text("游戏", "Games", "ゲーム")
    }
    val gamePrioritySummary = text(
        "各地区游戏通用。拖动或轻点手柄排序。",
        "All games use this order. Drag or tap a handle to reorder.",
        "全地域のゲームに適用。ドラッグまたはタップで並べ替えます。",
    )
    val automaticArtwork = text("自动选择", "Automatic", "自動選択")
    val automaticArtworkHint = text(
        "按图标来源优先级选择。也可以指定下方原图，由 MonoIcon 直接生成图标。",
        "Use the source priority, or choose an original below for MonoIcon to process directly.",
        "優先順位に従います。下の画像を選ぶと、MonoIcon がその画像から直接生成します。",
    )
    val apkArtwork = text("应用原图", "Original app icon", "アプリの元のアイコン")
    val hyperOsArtwork = text("HyperOS 预置图标", "HyperOS stock icon", "HyperOS 標準アイコン")
    val artworkUnavailable = text(
        "预置图标不可用，已按来源优先级选择。",
        "The stock icon is unavailable. Using the source priority.",
        "標準アイコンが利用できないため、優先順位に従います。",
    )
    fun sourcePrioritySummary(hasEnabledSources: Boolean) = if (hasEnabledSources) {
        text(
            "越靠上越优先。拖动手柄排序，轻点选择位置。",
            "Highest priority first. Drag or tap a handle to reorder.",
            "上から順に優先します。ドラッグで並べ替え、タップで順位を選べます。",
        )
    } else {
        text("来源已全部关闭，保留应用原图。", "All sources are off. The original app icon is used.", "すべてオフのため、元のアイコンを使います。")
    }
    val inheritSourcePriority = text("使用全局优先级", "Use global priority", "全体の優先順位を使う")
    fun inheritSourcePriorityHint(sourceGroup: IconSourceGroup): String {
        val group = sourceGroupName(sourceGroup)
        return text(
            "跟随“$group”的优先级。关闭后可单独设置。",
            "Using the priority for “$group”. Turn off to customize this app.",
            "「$group」の優先順位を使います。オフにすると個別に設定できます。",
        )
    }
    val perAppTitle = text("应用图标定制", "App icon customization", "アプリ別設定")
    val perAppPermissionRequired = text("需授权读取已安装应用列表", "Permission to read installed apps is required", "インストール済みアプリの一覧を読み取る権限が必要です")
    val perAppGrantPermission = text("授权读取已安装应用列表", "Allow access to installed apps", "インストール済みアプリへのアクセスを許可")
    val generatedBorderOnly = text("适用于 HyperOS 预置图标和 MonoIcon 生成图标", "For HyperOS stock icons and MonoIcon generated icons", "HyperOS 標準アイコンと MonoIcon 生成アイコンに適用")
    val artworkRoundness = text("图案圆角", "Artwork roundness", "図柄の角丸")
    val artworkCutout = text("图案镂空", "Artwork cutout", "図柄の切り抜き")
    val cutoutWallpaper = text("壁纸", "Wallpaper", "壁紙")
    val cutoutBackground = text("图标底色", "Icon background", "アイコンの背景色")
    val solidFillInactive = text("纯色填充未生效", "Solid fill inactive", "単色塗りは適用されません")
    val solidFillUnavailable = text(
        "此应用不支持纯色填充", "Solid fill is unavailable for this app.", "このアプリでは単色塗りを使用できません",
    )
    val solidFillConditions = text(
        "纯色填充需同时满足以下条件\n1. 非系统应用（不含可卸载的预装工具）\n2. 图标由 MonoIcon 生成",
        "Solid fill requires both conditions\n1. The app is not a system app or a removable preinstalled utility.\n2. MonoIcon generated the icon.",
        "単色塗りには次の両方の条件が必要です。\n1. システムアプリ以外であること（削除できる標準ツールも対象外）\n2. MonoIcon が生成したアイコンであること",
    )
    val solidFillFeedback = text(
        "效果因应用而异。符合条件但显示不佳时，请",
        "Results vary by app. If an eligible icon looks wrong, please ",
        "アプリによっては表示が崩れることがあります。条件を満たしても表示に問題がある場合は、",
    )
    val reportSolidFill = text("提交 Issue", "open an issue", "Issue を作成してください")
    val artworkTransparency = text("图案透明度", "Artwork transparency", "図柄の透明度")
    val artworkTransparencySummary = text(
        "调到 100% 时只显示图标底色",
        "At 100%, only the icon background remains.",
        "100% にするとアイコンの背景色だけが表示されます。",
    )
    val opaqueArtwork = text("不透明", "Opaque", "不透明")
    val transparentArtwork = text("完全透明", "Transparent", "完全に透明")
    fun cutoutLabel(target: ArtworkCutoutTarget) = when (target) {
        ArtworkCutoutTarget.WALLPAPER -> cutoutWallpaper
        ArtworkCutoutTarget.ICON_BACKGROUND -> text("内描边", "Inner outline", "内側の輪郭")
        ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT -> text("半透明", "Translucent", "半透明")
        ArtworkCutoutTarget.ICON_BACKGROUND_SOLID -> text("纯色填充", "Solid fill", "単色塗り")
    }
    fun cutoutValue(target: ArtworkCutoutTarget, transparency: Int) =
        if (target == ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT) "${cutoutLabel(target)} $transparency%"
        else cutoutLabel(target)
    fun artworkCutoutSummary(target: ArtworkCutoutTarget?) = when (target) {
        null -> text(
            "选择让壁纸或图标底色透过图案显示",
            "Choose whether the artwork reveals the wallpaper or the icon background.",
            "図柄の部分に壁紙とアイコンの背景色のどちらを表示するか選べます。",
        )
        ArtworkCutoutTarget.WALLPAPER -> text(
            "保留图标底色，让壁纸透过图案显示",
            "Keep the icon background and let the wallpaper show through the artwork.",
            "アイコンの背景色を残し、図柄の部分から壁紙が透けて見えるようにします。",
        )
        ArtworkCutoutTarget.ICON_BACKGROUND -> text(
            "沿图案内侧描边，中心透出图标底色",
            "Outline the artwork on the inside to reveal the icon background.",
            "図柄の内側に輪郭を描き、中央にアイコンの背景色を表示します。",
        )
        ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT -> text(
            "调整图案透明度，让图标底色透出来",
            "Adjust the artwork transparency to reveal the icon background.",
            "図柄の透明度を調整し、アイコンの背景色が透けて見えるようにします。",
        )
        ArtworkCutoutTarget.ICON_BACKGROUND_SOLID -> text(
            "用前景色填充图案，细节显示为图标底色",
            "Fill the artwork with the foreground color and show details in the icon background color.",
            "図柄を前景色で塗り、細部をアイコンの背景色で表示します。",
        )
    }
    val artworkRoundnessSummary = text("调整内层图案的圆角", "Round the inner artwork", "内側の図柄の角丸を調整します") + "\n$generatedBorderOnly"
    val artworkNoRoundness = text("无圆角", "No rounding", "角丸なし")
    val artworkFollowIconRoundness = text("图案跟随图标圆角", "Artwork follows icon roundness", "図柄も同じ角丸にする")
    val artworkFollowIconSummary = text("内层图案使用图标圆角，独立图案圆角暂停生效", "Use icon roundness for the inner artwork; independent artwork roundness is disabled", "内側の図柄にアイコンの角丸を使用し、図柄の個別の角丸は無効になります")
    val artworkIndependentSummary = text("内层图案使用独立的图案圆角", "Use independent roundness for the inner artwork", "図柄に別の角丸を使います")
    val artworkFollowingIcon = text("已跟随图标圆角，关闭跟随后可调整", "Following icon roundness; turn off following to adjust", "アイコンの角丸に合わせています。合わせる設定を無効にすると調整できます")
    val on = text("开启", "On", "有効")
    val off = text("关闭", "Off", "無効")
    val perAppSummary = text("单独设置图标来源优先级和外观", "Customize source priority and appearance for each app", "アプリごとにアイコンの優先順位と外観を設定します")
    val perAppHint = text("列表显示桌面应用及其原始图标。点击应用可单独调整图标来源优先级和外观。", "The list shows launcher apps with their original icons. Open an app to customize its source priority and appearance.", "ランチャーのアプリと元のアイコンを表示します。アプリを開くと、優先順位と外観を設定できます。")
    val followDefault = text("跟随默认", "Follow default", "標準に従う")
    val custom = text("自定义", "Custom", "カスタム")
    val sourceLoading = text("正在加载图标资源…", "Loading icon source…", "アイコンの取得元を読み込んでいます…")
    val sourceUnavailable = text("图标资源暂时不可用", "Icon source is temporarily unavailable", "アイコンの取得元は一時的に利用できません")
    val noGeneratedExamples = text("当前没有适用的图标", "No current icons support this setting", "この設定に対応するアイコンはありません")
    val lawniconsSample = text("Lawnicons 3 示例", "Lawnicons 3 example", "Lawnicons 3 の例")
    val search = text("搜索应用名称或包名", "Search app name or package", "アプリ名またはパッケージ名で検索")
    val filters = text("筛选器", "Filters", "フィルター")
    val clearFilters = text("清除筛选", "Clear filters", "条件をクリア")
    val clearSearch = text("清除搜索", "Clear search", "検索をクリア")
    val all = text("全部", "All", "すべて")
    val noFilters = text("全部", "All", "条件なし")
    val defaultFilter = text("默认", "Default", "標準のまま")
    val hasNative = text("应用自带主题化图标", "Native themed icon", "アプリ内蔵アイコン")
    val hasLawnicons = text("有对应 Lawnicons 3 资源", "Lawnicons 3 resource", "Lawnicons 3 対応")
    val hasPerfectIcons = text("有对应 Perfect Icons 资源", "Perfect Icons resource", "Perfect Icons 対応")
    val available = text("有", "Available", "あり")
    val unavailable = text("无", "Unavailable", "なし")
    val noMatches = text("没有符合条件的应用", "No matching apps", "条件に一致するアプリはありません")
    val noApps = text("没有可设置的应用", "No apps available", "設定できるアプリがありません")
    val loading = text("正在加载应用…", "Loading apps…", "アプリを読み込んでいます…")
    val error = text("无法加载应用列表", "Couldn't load apps", "アプリの一覧を読み込めません")
    val edit = text("调整参数", "Edit settings", "設定を調整")
    val collapse = text("收起参数", "Collapse settings", "設定を閉じる")
    val resetApp = text("全部恢复默认", "Reset all to defaults", "すべてデフォルトに戻す")
    fun originalIconDescription(label: String) = text("$label，应用原始图标", "$label, original app icon", "$label、アプリの元のアイコン")
    fun resultCount(count: Int) = text("$count 个应用", if (count == 1) "1 app" else "$count apps", "$count 件のアプリ")
    fun defaultValue(value: Int) = "$followDefault ($value%)"
    fun customValue(value: Int) = "$custom ($value%)"
    fun currentSource(source: IconSource?): String {
        val name = sourceName(source)
        return text("正在使用 $name", "Using $name", "$name を使用中")
    }

    fun sourceName(source: IconSource?): String = when (source) {
        IconSource.HYPER_OS -> hyperOsArtwork
        IconSource.NATIVE -> text("应用原生", "App native", "アプリ内蔵")
        IconSource.PERFECT_ICONS -> "Perfect Icons"
        IconSource.LAWNICONS -> "Lawnicons 3"
        IconSource.GENERATED -> text("MonoIcon 生成", "MonoIcon generated", "MonoIcon 生成")
        null -> text("应用原始图标", "Original app icon", "元のアイコン")
    }

    fun moveSource(source: IconSource, up: Boolean): String {
        val name = sourceName(source)
        return if (up) text("上移 $name", "Move $name up", "$name を上へ移動")
        else text("下移 $name", "Move $name down", "$name を下へ移動")
    }

    fun reorderSource(source: IconSource): String {
        val name = sourceName(source)
        return text("调整 $name 的优先级", "Reorder $name", "${name}の優先順位を変更")
    }

    fun positionOption(position: Int) = text("第 $position 位", "Position $position", "${position}番目")
    fun sourcePosition(position: Int, count: Int) = text(
        "第 $position 位，共 $count 个来源", "Position $position of $count", "${count}件中${position}番目",
    )
}

@Composable
internal fun rememberIconPreferencesStrings(): IconPreferencesStrings {
    val uiLanguage = LocalStrings.current.uiLanguage
    return remember(uiLanguage) { IconPreferencesStrings(uiLanguage) }
}
