package com.jerrey.monoicon.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.jerrey.monoicon.config.IconSource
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
    val inheritSourcePriorityHint = text(
        "关闭后可单独设置此应用的来源和顺序。",
        "Turn off to choose sources and their order for this app.",
        "オフにすると、このアプリの取得元と優先順位を変更できます。",
    )
    val perAppTitle = text("应用图标定制", "App icon customization", "アプリ別設定")
    val perAppPermissionRequired = text("需授权读取已安装应用列表", "Permission to read installed apps is required", "インストール済みアプリの一覧を読み取る権限が必要です")
    val perAppGrantPermission = text("授权读取已安装应用列表", "Allow access to installed apps", "インストール済みアプリへのアクセスを許可")
    val generatedBorderOnly = text("仅作用于 MonoIcon 生成图标", "For MonoIcon generated icons only", "MonoIcon 生成アイコンのみ")
    val artworkRoundness = text("图案圆角", "Artwork roundness", "図柄の角丸")
    val artworkRoundnessSummary = text("调整 MonoIcon 生成图标内层图案的圆角", "Round the inner artwork of MonoIcon generated icons", "MonoIcon で生成されたアイコンの内側の図柄の角丸を調整します")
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
    val noGeneratedExamples = text("当前图标中没有使用 MonoIcon 生成的图标", "None of the current icons use MonoIcon generation", "現在、MonoIcon で生成されたアイコンはありません")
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
