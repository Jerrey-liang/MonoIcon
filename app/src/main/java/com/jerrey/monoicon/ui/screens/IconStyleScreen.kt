// Controls adapted from KernelSU SettingsMiuix and ColorPaletteScreenMiuix, GPL-3.0-or-later.
package com.jerrey.monoicon.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BorderOuter
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.DesignServices
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.IconSourceGroup
import com.jerrey.monoicon.theme.color.dynamic.Material2025ColorEngine
import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.ui.liquid.LiquidSlider
import com.jerrey.monoicon.ui.liquid.LiquidSegmentedPicker
import com.jerrey.monoicon.ui.liquid.LiquidSwitchPreference
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import com.jerrey.monoicon.ui.liquid.LiquidArrowPreference
import com.jerrey.monoicon.ui.liquid.LiquidDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private const val TAG = "MonoIcon.Settings"

/** Keep the editor and its pinned previews in sync after returning to the app. */
@Composable
internal fun ObserveIconStyleConfig(onChange: (String?) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val refresh by rememberUpdatedState(onChange)
    DisposableEffect(lifecycle) {
        val listener: (String?) -> Unit = { key -> scope.launch { refresh(key) } }
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false else refresh(null)
            }
        }
        ConfigManager.addOnConfigChangedListener(listener)
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            ConfigManager.removeOnConfigChangedListener(listener)
        }
    }
}

/**
 * Default source, appearance subpages, per-app settings and icon colours.
 * The shared top-bar power menu applies changes that require a scope restart.
 */
@Composable
fun IconStyleScreen(
    variant: String,
    onVariantChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onTitleBottomPositioned: ((Int) -> Unit)? = null,
    onOpenLawniconsApps: () -> Unit = {},
    onOpenParameter: (IconStyleParameter) -> Unit = {},
    onOpenWallpaperColorSource: () -> Unit = {},
    canCustomizeAppIcons: Boolean = true,
    onRequestInstalledAppsPermission: (() -> Unit)? = null,
    onCutoutPreview: (Int?) -> Unit = {},
) {
    val strings = LocalStrings.current
    val labels = rememberIconPreferencesStrings()
    val wallpaperColorStrings = rememberWallpaperColorSourceStrings()
    val wallpaperColorMode by ConfigManager.wallpaperColorMode.collectAsState()
    var sourceChain by remember { mutableStateOf(ConfigManager.getDefaultIconSourceChainFromUi()) }
    var mainlandSourceChain by remember { mutableStateOf(ConfigManager.getMainlandIconSourceChainFromUi()) }
    var gameSourceChain by remember { mutableStateOf(ConfigManager.getGameIconSourceChainFromUi()) }
    var selectedGroup by rememberSaveable { mutableStateOf(IconSourceGroup.OTHER) }
    var roundness by remember { mutableIntStateOf(ConfigManager.getIconRoundnessPercentFromUi()) }
    var iconSize by remember { mutableIntStateOf(ConfigManager.getIconSizePercentFromUi()) }
    var borderSize by remember { mutableIntStateOf((ConfigManager.getGeneratedIconBorderRatioFromUi() * 100f).roundToInt()) }
    var artworkRoundness by remember { mutableIntStateOf(ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()) }
    var artworkFollowRoundness by remember { mutableStateOf(ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi()) }
    var artworkCutout by remember { mutableStateOf(ConfigManager.getArtworkCutoutFromUi()) }
    var cutoutTarget by remember { mutableStateOf(ConfigManager.getArtworkCutoutTargetFromUi()) }
    var cutoutTransparency by remember { mutableIntStateOf(ConfigManager.getArtworkCutoutTransparencyFromUi()) }
    var colorEngine by remember { mutableStateOf(ConfigManager.getColorEngineIdFromUi()) }
    var restartHint by rememberSaveable { mutableStateOf(false) }
    ObserveIconStyleConfig {
        sourceChain = ConfigManager.getDefaultIconSourceChainFromUi()
        mainlandSourceChain = ConfigManager.getMainlandIconSourceChainFromUi()
        gameSourceChain = ConfigManager.getGameIconSourceChainFromUi()
        roundness = ConfigManager.getIconRoundnessPercentFromUi()
        iconSize = ConfigManager.getIconSizePercentFromUi()
        borderSize = (ConfigManager.getGeneratedIconBorderRatioFromUi() * 100f).roundToInt()
        artworkRoundness = ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()
        artworkFollowRoundness = ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi()
        artworkCutout = ConfigManager.getArtworkCutoutFromUi()
        cutoutTarget = ConfigManager.getArtworkCutoutTargetFromUi()
        cutoutTransparency = ConfigManager.getArtworkCutoutTransparencyFromUi()
        colorEngine = ConfigManager.getColorEngineIdFromUi()
    }

    Column(modifier = modifier.padding(top = 12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(PageSpacing.betweenCards)) {
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                val group = selectedGroup
                val selectedChain = when (group) {
                    IconSourceGroup.OTHER -> sourceChain
                    IconSourceGroup.MAINLAND -> mainlandSourceChain
                    IconSourceGroup.GAME -> gameSourceChain
                }
                BasicComponent(
                    title = labels.sourcePriority,
                    summary = when {
                        selectedChain.enabled.isEmpty() -> labels.sourcePrioritySummary(false)
                        group == IconSourceGroup.GAME -> labels.gamePrioritySummary
                        else -> labels.sourcePrioritySummary(true)
                    },
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Style) },
                    modifier = Modifier.testTag("default-icon-source-priority"),
                )
                LiquidSegmentedPicker(
                    tabs = IconSourceGroup.entries.map(labels::sourceGroupName),
                    adaptLabels = true,
                    selectedTabIndex = group.ordinal,
                    onTabSelected = { selectedGroup = IconSourceGroup.entries[it] },
                    modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp)
                        .testTag("icon-source-groups"),
                )
                // A handle's open position menu or active drag belongs to just one group.
                key(group) {
                    IconSourcePriority(
                        chain = selectedChain,
                        tag = when (group) {
                            IconSourceGroup.OTHER -> "default-icon-source"
                            IconSourceGroup.MAINLAND -> "mainland-icon-source"
                            IconSourceGroup.GAME -> "game-icon-source"
                        },
                        onChange = { chain ->
                            when (group) {
                                IconSourceGroup.OTHER -> {
                                    sourceChain = chain
                                    ConfigManager.setDefaultIconSourceChain(chain)
                                }
                                IconSourceGroup.MAINLAND -> {
                                    mainlandSourceChain = chain
                                    ConfigManager.setMainlandIconSourceChain(chain)
                                }
                                IconSourceGroup.GAME -> {
                                    gameSourceChain = chain
                                    ConfigManager.setGameIconSourceChain(chain)
                                }
                            }
                            restartHint = true
                        },
                    )
                }
            }

            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                LiquidArrowPreference(
                    title = strings.iconRoundness,
                    summary = "$roundness%",
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.RoundedCorner) },
                    modifier = Modifier.testTag("open-icon-roundness"),
                    onClick = { onOpenParameter(IconStyleParameter.ROUNDNESS) },
                )
                LiquidArrowPreference(
                    title = labels.artworkRoundness,
                    summary = if (artworkFollowRoundness) labels.artworkFollowingIcon else "$artworkRoundness%\n${labels.generatedBorderOnly}",
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.RoundedCorner) },
                    modifier = Modifier.testTag("open-artwork-roundness"),
                    onClick = { onOpenParameter(IconStyleParameter.ARTWORK_ROUNDNESS) },
                )
                LiquidArrowPreference(
                    title = strings.iconSize,
                    summary = "$iconSize%",
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.AspectRatio) },
                    modifier = Modifier.testTag("open-icon-size"),
                    onClick = { onOpenParameter(IconStyleParameter.SIZE) },
                )
                LiquidArrowPreference(
                    title = strings.iconBorderSize,
                    summary = "$borderSize%\n${labels.generatedBorderOnly}",
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.BorderOuter) },
                    modifier = Modifier.testTag("open-icon-border-size"),
                    onClick = { onOpenParameter(IconStyleParameter.BORDER) },
                )
                LiquidSwitchPreference(
                    title = labels.artworkCutout,
                    summary = labels.artworkCutoutSummary(cutoutTarget.takeIf { artworkCutout }),
                    checked = artworkCutout,
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Tonality) },
                    modifier = Modifier.testTag("artwork-cutout"),
                    onCheckedChange = {
                        artworkCutout = it
                        restartHint = true
                        ConfigManager.setArtworkCutout(it)
                    },
                )
                ArtworkCutoutPicker(
                    visible = artworkCutout, selected = cutoutTarget, tag = "artwork-cutout",
                    allowSolidFill = true,
                    transparency = cutoutTransparency, onPreview = onCutoutPreview,
                    onTransparencyChange = {
                        cutoutTransparency = it
                        restartHint = true
                        ConfigManager.setArtworkCutoutTransparency(it)
                    },
                    onSelect = {
                        cutoutTarget = it
                        restartHint = true
                        ConfigManager.setArtworkCutoutTarget(it)
                    },
                )
                SolidFillNotice(artworkCutout && cutoutTarget == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
                LiquidArrowPreference(
                    title = labels.perAppTitle,
                    summary = if (canCustomizeAppIcons) labels.perAppSummary else labels.perAppPermissionRequired,
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Apps) },
                    modifier = Modifier.testTag("open-app-icon-settings").semantics(mergeDescendants = true) {
                        if (!canCustomizeAppIcons) disabled()
                    },
                    enabled = canCustomizeAppIcons,
                    onClick = onOpenLawniconsApps,
                )
                if (!canCustomizeAppIcons && onRequestInstalledAppsPermission != null) {
                    LiquidArrowPreference(
                        title = labels.perAppGrantPermission,
                        modifier = Modifier.testTag("grant-installed-apps-permission"),
                        onClick = onRequestInstalledAppsPermission,
                    )
                }
            }

            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                LiquidArrowPreference(
                    title = wallpaperColorStrings.title,
                    summary = wallpaperColorStrings.modeName(wallpaperColorMode),
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Palette) },
                    modifier = Modifier.testTag("open-wallpaper-color-source"),
                    onClick = onOpenWallpaperColorSource,
                )
                val engines = IconColorEngineId.entries
                val selectedEngine = IconColorEngineId.fromId(colorEngine)
                val engineSummary = when (selectedEngine) {
                    IconColorEngineId.MATERIAL_2025 -> strings.colorEngine2025Summary
                    IconColorEngineId.MATERIAL_3 -> strings.colorEngineMaterial3Summary
                    IconColorEngineId.ANDROID_WALLPAPER -> if (wallpaperColorMode == WallpaperColorMode.CUSTOM)
                        wallpaperColorStrings.customAndroidEngine else strings.colorEngineAndroidWallpaperSummary
                }
                LiquidDropdownPreference(
                    title = strings.colorEngine,
                    summary = engineSummary,
                    items = engines.map {
                        when (it) {
                            IconColorEngineId.MATERIAL_2025 -> strings.colorEngine2025
                            IconColorEngineId.MATERIAL_3 -> strings.colorEngineMaterial3
                            IconColorEngineId.ANDROID_WALLPAPER -> strings.colorEngineAndroidWallpaper
                        }
                    },
                    selectedIndex = engines.indexOf(selectedEngine),
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.DesignServices) },
                    modifier = Modifier.testTag("icon-color-engine"),
                    onSelectedIndexChange = { index ->
                        val id = engines[index].id
                        colorEngine = id
                        restartHint = true
                        ConfigManager.setColorEngineId(id)
                        logi(TAG, "colorEngine=$id")
                    },
                )
                val variants = Material2025ColorEngine.VariantId.entries
                LiquidDropdownPreference(
                    title = strings.colorVariant,
                    summary = strings.colorVariantSummary,
                    items = strings.colorVariants,
                    selectedIndex = variants.indexOf(Material2025ColorEngine.VariantId.fromId(variant)),
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Style) },
                    modifier = Modifier.testTag("icon-color-style"),
                    onSelectedIndexChange = { index ->
                        val id = variants[index].id
                        onVariantChange(id)
                        restartHint = true
                        ConfigManager.setVariantId(id)
                        logi(TAG, "variant=$id")
                    },
                )
            }

            AnimatedIconSettingsContent(visible = restartHint) {
                Text(
                    text = strings.restartHint,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = PageSpacing.gutter),
                )
            }
        }
    }
}

/** The style tab uses the same pinned preview host as its parameter subpages. */
@Composable
internal fun GlobalIconStylePreview(variant: String, cutoutDraft: Int? = null) {
    var defaults by remember { mutableStateOf(ConfigManager.getEffectiveIconStyleFromUi(null)) }
    var mainlandSourceChain by remember { mutableStateOf(ConfigManager.getMainlandIconSourceChainFromUi()) }
    var gameSourceChain by remember { mutableStateOf(ConfigManager.getGameIconSourceChainFromUi()) }
    var colorEngine by remember { mutableStateOf(ConfigManager.getColorEngineIdFromUi()) }
    var revision by remember { mutableIntStateOf(0) }
    ObserveIconStyleConfig { key ->
        defaults = ConfigManager.getEffectiveIconStyleFromUi(null)
        mainlandSourceChain = ConfigManager.getMainlandIconSourceChainFromUi()
        gameSourceChain = ConfigManager.getGameIconSourceChainFromUi()
        colorEngine = ConfigManager.getColorEngineIdFromUi()
        if (key == null) revision++
    }
    IconStylePreview(
        roundnessPercent = defaults.roundnessPercent,
        sizePercent = defaults.sizePercent,
        colorEngineId = colorEngine,
        variantId = variant,
        sourceChain = defaults.sourceChain,
        mainlandSourceChain = mainlandSourceChain,
        gameSourceChain = gameSourceChain,
        configRevision = revision,
        generatedIconBorderRatio = defaults.generatedBorderRatio,
        generatedArtworkRadiusFraction = defaults.generatedArtworkRadiusFraction,
        cutoutTarget = defaults.activeCutout,
        cutoutTransparency = cutoutDraft ?: defaults.artworkCutoutTransparency,
        modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(top = 12.dp, bottom = 12.dp),
    )
}

@Composable
internal fun SolidFillNotice(visible: Boolean) {
    AnimatedIconSettingsContent(visible) {
        val words = rememberIconPreferencesStrings()
        val handler = LocalUriHandler.current
        val colors = MiuixTheme.colorScheme
        val accent = colors.primary
        val notice = remember(words, handler, accent) {
            buildAnnotatedString {
                appendLine(words.solidFillConditions)
                append(words.solidFillFeedback)
                val url = "https://github.com/Jerrey-liang/MonoIcon/issues/new"
                val link = TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline))
                withLink(LinkAnnotation.Url(url, link) { runCatching { handler.openUri(url) } }) {
                    append(words.reportSolidFill)
                }
            }
        }
        BasicText(notice, style = MiuixTheme.textStyles.footnote1.copy(color = colors.onSurfaceVariantSummary),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp)
                .testTag("solid-fill-notice"))
    }
}

private val sharedBackgroundEffects = listOf(
    ArtworkCutoutTarget.ICON_BACKGROUND,
    ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT,
)
private val generatedBackgroundEffects = listOf(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID) + sharedBackgroundEffects

@Composable
internal fun ArtworkCutoutPicker(
    visible: Boolean,
    selected: ArtworkCutoutTarget,
    tag: String,
    allowSolidFill: Boolean,
    transparency: Int,
    onPreview: (Int?) -> Unit,
    onTransparencyChange: (Int) -> Unit,
    onSelect: (ArtworkCutoutTarget) -> Unit,
) {
    val wallpaper = ArtworkCutoutTarget.WALLPAPER
    val translucent = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT
    val effects = if (allowSolidFill) generatedBackgroundEffects else sharedBackgroundEffects
    var lastEffect by rememberSaveable(tag) { mutableStateOf(ArtworkCutoutTarget.DEFAULT) }
    val previous = lastEffect.takeIf { it in effects } ?: effects.first()
    AnimatedIconSettingsContent(visible) {
        val words = rememberIconPreferencesStrings()
        val background = selected != wallpaper
        Column {
            LiquidSegmentedPicker(
                tabs = listOf(words.cutoutWallpaper, words.cutoutBackground),
                adaptLabels = true,
                selectedTabIndex = if (background) 1 else 0,
                onTabSelected = { index ->
                    if (visible && index == 0 && background) {
                        lastEffect = selected
                        onSelect(wallpaper)
                    } else if (visible && index == 1 && !background) {
                        onSelect(previous)
                    }
                },
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).testTag("$tag-target"),
            )
            AnimatedIconSettingsContent(background) {
                LiquidSegmentedPicker(
                    tabs = effects.map(words::cutoutLabel),
                    adaptLabels = true,
                    selectedTabIndex = effects.indexOf(selected.takeIf { it in effects } ?: previous),
                    onTabSelected = { index ->
                        val effect = effects.getOrNull(index) ?: return@LiquidSegmentedPicker
                        if (visible && background && selected != effect) onSelect(effect)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).testTag("$tag-style"),
                )
            }
            AnimatedIconSettingsContent(selected == translucent) {
                var draft by remember(tag) { mutableStateOf<Int?>(null) }
                val preview by rememberUpdatedState(onPreview)
                DisposableEffect(tag) { onDispose { if (draft != null) preview(null) } }
                IconStyleSlider(
                    title = words.artworkTransparency, summary = words.artworkTransparencySummary,
                    icon = Icons.Rounded.Opacity, value = draft ?: transparency,
                    startLabel = words.opaqueArtwork, endLabel = words.transparentArtwork,
                    tag = "$tag-transparency", enabled = visible && selected == translucent,
                    onValueChange = { draft = it; preview(it) },
                    onValueChangeFinished = {
                        if (visible && selected == translucent) draft?.let(onTransparencyChange)
                        draft = null
                        preview(null)
                    },
                )
            }
        }
    }
}

/** KernelSU's BasicComponent + bottomAction Slider layout, with explicit endpoints. */
@Composable
internal fun IconStyleSlider(
    title: String,
    summary: String,
    icon: ImageVector,
    value: Int,
    startLabel: String,
    endLabel: String,
    tag: String,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean = true,
) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = { IconStylePreferenceIcon(icon) },
        endActions = {
            Text("$value%", color = MiuixTheme.colorScheme.onSurfaceVariantActions)
        },
        bottomAction = {
            Column {
                LiquidSlider(
                    value = value.toFloat(),
                    onValueChange = { onValueChange(it.roundToInt().coerceIn(0, 100)) },
                    onValueChangeFinished = onValueChangeFinished,
                    valueRange = 0f..100f,
                    enabled = enabled,
                    modifier = Modifier.testTag(tag).semantics { contentDescription = title },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(startLabel, style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Text(endLabel, style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        },
    )
}

@Composable
internal fun IconStylePreferenceIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 6.dp),
        tint = MiuixTheme.colorScheme.onBackground)
}
