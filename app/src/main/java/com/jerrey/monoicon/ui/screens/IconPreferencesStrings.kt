package com.jerrey.monoicon.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.jerrey.monoicon.config.IconSourceStyle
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
    val defaultStyle = text("默认图标风格", "Default icon style", "デフォルトのアイコンスタイル")
    val defaultStyleSummary = text("设置应用默认优先使用的图标资源", "Choose the preferred icon source for apps", "アプリに優先して使用するアイコンの取得元を設定します")
    val perAppTitle = text("应用图标定制", "App icon customization", "アプリアイコンのカスタマイズ")
    val perAppPermissionRequired = text("需授权读取已安装应用列表", "Permission to read installed apps is required", "インストール済みアプリの一覧を読み取る権限が必要です")
    val perAppGrantPermission = text("授权读取已安装应用列表", "Allow access to installed apps", "インストール済みアプリへのアクセスを許可")
    val generatedBorderOnly = text("仅作用于 MonoIcon 生成图标", "For MonoIcon generated icons only", "MonoIcon で生成されたアイコンにのみ適用されます")
    val artworkRoundness = text("图案圆角", "Artwork roundness", "図柄の角丸")
    val artworkRoundnessSummary = text("调整 MonoIcon 生成图标内层图案的圆角", "Round the inner artwork of MonoIcon generated icons", "MonoIcon で生成されたアイコンの内側の図柄の角丸を調整します")
    val artworkNoRoundness = text("无圆角", "No rounding", "角丸なし")
    val artworkFollowIconRoundness = text("图案跟随图标圆角", "Artwork follows icon roundness", "図柄をアイコンの角丸に合わせる")
    val artworkFollowIconSummary = text("内层图案使用图标圆角，独立图案圆角暂停生效", "Use icon roundness for the inner artwork; independent artwork roundness is disabled", "内側の図柄にアイコンの角丸を使用し、図柄の個別の角丸は無効になります")
    val artworkIndependentSummary = text("内层图案使用独立的图案圆角", "Use independent roundness for the inner artwork", "内側の図柄に個別の角丸を使用します")
    val artworkFollowingIcon = text("已跟随图标圆角，关闭跟随后可调整", "Following icon roundness; turn off following to adjust", "アイコンの角丸に合わせています。合わせる設定を無効にすると調整できます")
    val on = text("开启", "On", "有効")
    val off = text("关闭", "Off", "無効")
    val perAppSummary = text("单独设置图标风格、圆角、图案圆角、大小和白边", "Customize each app's style, icon and artwork roundness, size and border", "アプリごとにスタイル、アイコンと図柄の角丸、サイズ、縁取りを設定します")
    val perAppHint = text("仅显示桌面应用及其原始图标。点击应用定制支持的图标风格和参数，各项可独立跟随默认或自定义。", "This list shows desktop apps and their original icons. Open an app to customize its supported styles and settings independently.", "ランチャーに表示されるアプリと元のアイコンを一覧表示しています。アプリを開くと、対応しているスタイルと設定を個別にカスタマイズできます。")
    val followDefault = text("跟随默认", "Follow default", "デフォルトに従う")
    fun followDefaultStyle(style: IconSourceStyle) = text("跟随默认(${styleName(style)})", "Follow default (${styleName(style)})", "デフォルトに従う(${styleName(style)})")
    val customMatchesDefault = text("独立设置，当前与默认风格相同", "Custom setting; currently matches the default style", "個別設定です。現在はデフォルトのスタイルと同じです")
    val custom = text("自定义", "Custom", "カスタム")
    val nativeStyle = text("应用原生", "App native", "アプリのネイティブ")
    val nativeGeneratedStyle = text("原生 → MonoIcon", "Native → MonoIcon", "ネイティブ → MonoIcon")
    val lawniconsStyle = "Lawnicons"
    val generatedStyle = text("MonoIcon 生成", "MonoIcon generated", "MonoIcon 生成")
    val iconStyle = text("图标风格", "Icon style", "アイコンスタイル")
    val sourceLoading = text("正在加载图标资源…", "Loading icon source…", "アイコンの取得元を読み込んでいます…")
    val sourceUnavailable = text("图标资源暂时不可用", "Icon source is temporarily unavailable", "アイコンの取得元は一時的に利用できません")
    val search = text("搜索应用名称或包名", "Search app name or package", "アプリ名またはパッケージ名で検索")
    val filters = text("筛选器", "Filters", "フィルター")
    val clearFilters = text("清除筛选", "Clear filters", "フィルターを解除")
    val clearSearch = text("清除搜索", "Clear search", "検索をクリア")
    val all = text("全部", "All", "すべて")
    val defaultFilter = text("默认", "Default", "デフォルト")
    val hasNative = text("应用自带主题化图标", "Native themed icon", "アプリ内蔵のテーマ対応アイコン")
    val hasLawnicons = text("有对应 Lawnicons 资源", "Lawnicons resource", "対応する Lawnicons リソースあり")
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
    fun currentSource(style: IconSourceStyle) = text("当前资源：${styleName(style)}", "Current source: ${styleName(style)}", "現在の取得元：${styleName(style)}")
    fun styleName(style: IconSourceStyle): String = when (style) {
        IconSourceStyle.NATIVE -> nativeStyle
        IconSourceStyle.NATIVE_GENERATED -> nativeGeneratedStyle
        IconSourceStyle.LAWNICONS -> lawniconsStyle
        IconSourceStyle.GENERATED -> generatedStyle
    }
    fun styleSummary(style: IconSourceStyle, allowLawniconsFallback: Boolean = true): String = when (style) {
        IconSourceStyle.NATIVE -> if (allowLawniconsFallback)
            text("优先使用应用自带的主题化图标；缺失时使用 Lawnicons，再缺失时由 MonoIcon 生成", "Prefer the app's native themed icon, then Lawnicons, then MonoIcon generation", "アプリ内蔵のテーマ対応アイコンを優先し、ない場合は Lawnicons を使用し、それもない場合は MonoIcon で生成します")
        else text("优先使用应用自带的主题化图标；缺失时由 MonoIcon 生成", "Prefer the app's native themed icon, then MonoIcon generation", "アプリ内蔵のテーマ対応アイコンを優先し、ない場合は MonoIcon で生成します")
        IconSourceStyle.NATIVE_GENERATED -> text("优先使用应用自带的主题化图标；缺失时直接由 MonoIcon 生成", "Prefer the app's native themed icon, then MonoIcon generation directly", "アプリ内蔵のテーマ対応アイコンを優先し、ない場合はすぐに MonoIcon で生成します")
        IconSourceStyle.LAWNICONS -> text("优先使用 Lawnicons；缺失时依次使用应用原生主题化图标、MonoIcon 生成", "Prefer Lawnicons, then the app's native themed icon, then MonoIcon generation", "Lawnicons を優先し、ない場合は順にアプリ内蔵のテーマ対応アイコン、MonoIcon で生成します")
        IconSourceStyle.GENERATED -> text("始终由 MonoIcon 处理应用原始图标", "Always let MonoIcon process the app's original icon", "常に MonoIcon でアプリの元のアイコンを処理します")
    }
}

@Composable
internal fun rememberIconPreferencesStrings(): IconPreferencesStrings {
    val uiLanguage = LocalStrings.current.uiLanguage
    return remember(uiLanguage) { IconPreferencesStrings(uiLanguage) }
}
