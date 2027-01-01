// Settings controls and motion follow KernelSU's Miuix pages (GPL-3.0-or-later).
package com.jerrey.monoicon.ui.screens

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BorderOuter
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.theme.color.dynamic.IconThemeColors
import com.jerrey.monoicon.theme.render.forSource
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.liquid.LiquidRadioPreference
import com.jerrey.monoicon.ui.liquid.LiquidSwitchPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import com.jerrey.monoicon.ui.liquid.LiquidTextButton
import com.jerrey.monoicon.ui.liquid.LiquidDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private class AppDetailResources {
    var loaded by mutableStateOf<LawniconsApp?>(null)
}

internal fun LawniconsApp.supportsSource(source: IconSource): Boolean = when (source) {
    IconSource.HYPER_OS -> hasHyperOsArtwork
    IconSource.NATIVE -> hasNativeMonochrome
    IconSource.PERFECT_ICONS -> hasPerfectIcons
    IconSource.LAWNICONS -> hasLawnicons
    IconSource.GENERATED -> true
}

/** An app's draft uses the same wallpaper, mask renderer and pinned host as global controls. */
@Composable
fun AppIconSettingsScreen(
    app: LawniconsApp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    loadExample: suspend (Context, LawniconsApp, IconSourceChain, IconArtwork?) -> List<IconStyleExample> =
        IconStylePreviewRepository::loadAppExample,
    renderExamples: (suspend (List<IconStyleExample>, IconThemeColors, Int, Int, Float) -> List<Bitmap>)? = null,
    loadAppResources: suspend (Context, LawniconsApp) -> LawniconsApp =
        LawniconsAppsRepository::loadAppResources,
) {
    val strings = LocalStrings.current
    val words = rememberIconPreferencesStrings()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var overrides by remember(app.packageName) { mutableStateOf(ConfigManager.getAppIconOverridesFromUi(app.packageName)) }
    // Metadata is captured by the app list or by the background detail load after restoring a route.
    fun observedGroup() = IconSourceGroups.resolve(app.packageName, allowLookup = false)
    var sourceGroup by remember(app.packageName) { mutableStateOf(observedGroup()) }
    var defaults by remember(app.packageName) { mutableStateOf(ConfigManager.inheritedIconStyle(sourceGroup)) }
    var colorEngine by remember { mutableStateOf(ConfigManager.getColorEngineIdFromUi()) }
    var variant by remember { mutableStateOf(ConfigManager.getVariantIdFromUi()) }
    var dragging by remember(app.packageName) { mutableStateOf<IconStyleParameter?>(null) }
    var cutoutDraft by remember(app.packageName) { mutableStateOf<Int?>(null) }
    var revision by remember(app.packageName) { mutableIntStateOf(0) }
    var restartHint by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val effective = overrides.resolve(defaults)
    // A -> B -> A is a new load, even if A had previously supported a border.
    // Geometry changes retain the capability already confirmed by the real mask.
    val resources = remember(context, configuration, app, revision) { AppDetailResources() }
    var sourceResult by remember(resources, effective.sourceChain, effective.artwork) {
        mutableStateOf<List<IconStyleExample>?>(null)
    }
    val currentSource = sourceResult?.firstOrNull()
    val borderSupported = currentSource?.generatedBorderSupported == true
    val cutout = effective.activeCutout.forSource(currentSource?.masks)
    val inheritedPriority = overrides.sourceChain == null
    val detail = resources.loaded ?: app
    val availableOrder = effective.sourceChain.order.filter(detail::supportsSource)

    fun save(value: AppIconOverrides) {
        overrides = value.normalized()
        ConfigManager.setAppIconOverrides(app.packageName, overrides)
        restartHint = true
    }

    fun refreshInheritance() {
        sourceGroup = observedGroup()
        defaults = ConfigManager.inheritedIconStyle(sourceGroup)
    }

    ObserveIconStyleConfig { key ->
        val saved = ConfigManager.getAppIconOverridesFromUi(app.packageName)
        // A default update must not replace a slider's unsaved drag position.
        overrides = when (dragging) {
            IconStyleParameter.ROUNDNESS -> saved.copy(roundnessPercent = overrides.roundnessPercent)
            IconStyleParameter.SIZE -> saved.copy(sizePercent = overrides.sizePercent)
            IconStyleParameter.BORDER -> saved.copy(borderPercent = overrides.borderPercent)
            IconStyleParameter.ARTWORK_ROUNDNESS -> saved.copy(generatedArtworkRoundnessPercent = overrides.generatedArtworkRoundnessPercent)
            null -> saved
        }
        refreshInheritance()
        colorEngine = ConfigManager.getColorEngineIdFromUi()
        variant = ConfigManager.getVariantIdFromUi()
        if (key == null) revision++
    }
    DisposableEffect(context, app.packageName) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.data?.schemeSpecificPart == app.packageName) {
                    revision++
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    KernelLazyPage(
        title = app.label,
        onBack = onBack,
        modifier = modifier.testTag("app-icon-detail-${app.packageName}"),
        actions = { HomeTopBarActions(Modifier.testTag("app-icon-detail-restart")) },
        pinnedContent = {
            IconStylePreview(
                roundnessPercent = effective.roundnessPercent,
                sizePercent = effective.sizePercent,
                colorEngineId = colorEngine,
                variantId = variant,
                sourceChain = effective.sourceChain,
                configRevision = revision,
                generatedIconBorderRatio = effective.generatedBorderRatio,
                generatedArtworkRadiusFraction = effective.generatedArtworkRadiusFraction,
                cutoutTarget = cutout,
                cutoutTransparency = cutoutDraft ?: effective.artworkCutoutTransparency,
                loadExamples = load@{ context, chain ->
                    sourceResult = null
                    val refreshed = resources.loaded ?: try {
                        if (revision != 0) withContext(Dispatchers.Default) {
                            IconStylePreviewRepository.invalidateExamples()
                        }
                        loadAppResources(context, app).also {
                            currentCoroutineContext().ensureActive()
                            resources.loaded = it
                            if (sourceGroup != observedGroup()) {
                                refreshInheritance()
                                // A changed chain restarts the preview with the newly loaded resources.
                                if (overrides.resolve(defaults).sourceChain != chain) return@load emptyList()
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        app
                    }
                    currentCoroutineContext().ensureActive()
                    val examples = try {
                        loadExample(context, refreshed, chain, effective.artwork)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        currentCoroutineContext().ensureActive()
                        sourceResult = emptyList()
                        throw failure
                    }
                    currentCoroutineContext().ensureActive()
                    sourceResult = examples
                    examples
                },
                renderExamples = renderExamples,
                previewKey = "${app.identity}|${effective.artwork?.id.orEmpty()}",
                singleIcon = true,
                modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(vertical = 12.dp),
            )
        },
    ) {
        item(key = "app-package") {
            Column(
                modifier = Modifier.padding(horizontal = PageSpacing.titleStart).padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(app.packageName, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Text(
                    text = when {
                        currentSource != null -> words.currentSource(currentSource.iconSource)
                        sourceResult == null -> words.sourceLoading
                        else -> words.sourceUnavailable
                    },
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                if (currentSource?.iconSource == IconSource.GENERATED && !currentSource.masks.supportsSolidFill) {
                    Text(words.solidFillUnavailable, style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
        if (detail.hasHyperOsArtwork || effective.artwork != null) {
            item(key = "app-artwork") {
                AppArtworkPicker(detail, effective.artwork, revision) { artwork ->
                    if (artwork != overrides.artwork) save(overrides.copy(artwork = artwork))
                }
            }
        }
        if (effective.artwork == null) item(key = "app-source-priority") {
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(bottom = 12.dp)) {
                LiquidSwitchPreference(
                    title = words.inheritSourcePriority,
                    summary = when {
                        inheritedPriority -> words.inheritSourcePriorityHint(sourceGroup)
                        availableOrder.none { it in effective.sourceChain.enabled } -> words.sourcePrioritySummary(false)
                        availableOrder.size == 1 -> null
                        else -> words.sourcePrioritySummary(true)
                    },
                    checked = inheritedPriority,
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.Style) },
                    modifier = Modifier.testTag("app-icon-follow-global-${app.packageName}"),
                    onCheckedChange = { inherit ->
                        save(overrides.copy(sourceChain = if (inherit) null else defaults.sourceChain))
                    },
                )
                AnimatedIconSettingsContent(visible = !inheritedPriority) {
                    IconSourcePriority(
                        chain = effective.sourceChain,
                        visibleOrder = availableOrder,
                        tag = "app-icon-source-${app.packageName}",
                        onChange = { if (overrides.sourceChain != null) save(overrides.copy(sourceChain = it)) },
                    )
                }
            }
        }
        for (parameter in IconStyleParameter.entries) {
            if ((parameter == IconStyleParameter.BORDER || parameter == IconStyleParameter.ARTWORK_ROUNDNESS) && !borderSupported) continue
            item(key = parameter.tag) {
                val value = when (parameter) {
                    IconStyleParameter.ROUNDNESS -> effective.roundnessPercent
                    IconStyleParameter.SIZE -> effective.sizePercent
                    IconStyleParameter.BORDER -> effective.borderPercent
                    IconStyleParameter.ARTWORK_ROUNDNESS -> effective.generatedArtworkRoundnessPercent
                }
                val custom = when (parameter) {
                    IconStyleParameter.ROUNDNESS -> overrides.roundnessPercent != null
                    IconStyleParameter.SIZE -> overrides.sizePercent != null
                    IconStyleParameter.BORDER -> overrides.borderPercent != null
                    IconStyleParameter.ARTWORK_ROUNDNESS -> overrides.generatedArtworkRoundnessPercent != null
                }
                val tag = "app-${parameter.tag}-${app.packageName}"
                val icon = when (parameter) {
                    IconStyleParameter.ROUNDNESS -> Icons.Rounded.RoundedCorner
                    IconStyleParameter.SIZE -> Icons.Rounded.AspectRatio
                    IconStyleParameter.BORDER -> Icons.Rounded.BorderOuter
                    IconStyleParameter.ARTWORK_ROUNDNESS -> Icons.Rounded.RoundedCorner
                }
                fun changed(percent: Int?): AppIconOverrides = when (parameter) {
                    IconStyleParameter.ROUNDNESS -> overrides.copy(roundnessPercent = percent)
                    IconStyleParameter.SIZE -> overrides.copy(sizePercent = percent)
                    IconStyleParameter.BORDER -> overrides.copy(borderPercent = percent)
                    IconStyleParameter.ARTWORK_ROUNDNESS -> overrides.copy(generatedArtworkRoundnessPercent = percent)
                }
                Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(bottom = 12.dp)) {
                    LiquidDropdownPreference(
                        title = parameter.title(strings),
                        summary = if (parameter == IconStyleParameter.ARTWORK_ROUNDNESS && effective.generatedArtworkFollowIconRoundness)
                            words.artworkFollowingIcon else if (custom) words.customValue(value) else words.defaultValue(value),
                        startAction = { IconStylePreferenceIcon(icon) },
                        items = listOf(words.followDefault, words.custom),
                        selectedIndex = if (custom) 1 else 0,
                        enabled = parameter != IconStyleParameter.ARTWORK_ROUNDNESS || !effective.generatedArtworkFollowIconRoundness,
                        modifier = Modifier.testTag("$tag-mode"),
                        onSelectedIndexChange = { index ->
                            dragging = null
                            save(changed(if (index == 0) null else value))
                        },
                    )
                    AnimatedIconSettingsContent(visible = custom) {
                        IconStyleSlider(
                            title = parameter.title(strings),
                            summary = when (parameter) {
                                IconStyleParameter.ROUNDNESS -> strings.iconRoundnessSummary
                                IconStyleParameter.SIZE -> strings.iconSizeSummary
                                IconStyleParameter.BORDER -> strings.iconBorderSizeSummary
                                IconStyleParameter.ARTWORK_ROUNDNESS -> if (effective.generatedArtworkFollowIconRoundness)
                                    words.artworkFollowingIcon else words.artworkRoundnessSummary
                            },
                            icon = icon,
                            value = value,
                            startLabel = when (parameter) {
                                IconStyleParameter.ROUNDNESS -> strings.iconSystemShape
                                IconStyleParameter.SIZE -> strings.iconMonoiconSize
                                IconStyleParameter.BORDER -> strings.iconNoBorder
                                IconStyleParameter.ARTWORK_ROUNDNESS -> words.artworkNoRoundness
                            },
                            endLabel = when (parameter) {
                                IconStyleParameter.ROUNDNESS -> strings.iconCircleShape
                                IconStyleParameter.SIZE -> strings.iconSystemSize
                                IconStyleParameter.BORDER -> strings.iconDefaultBorder
                                IconStyleParameter.ARTWORK_ROUNDNESS -> strings.iconCircleShape
                            },
                            tag = tag,
                            enabled = parameter != IconStyleParameter.ARTWORK_ROUNDNESS || !effective.generatedArtworkFollowIconRoundness,
                            onValueChange = { percent -> dragging = parameter; overrides = changed(percent) },
                            onValueChangeFinished = { dragging = null; save(overrides) },
                        )
                    }
                    if (parameter == IconStyleParameter.ROUNDNESS && borderSupported) {
                        AppSwitchOverride(
                            title = words.artworkFollowIconRoundness,
                            summary = if (effective.generatedArtworkFollowIconRoundness) words.artworkFollowIconSummary else words.artworkIndependentSummary,
                            icon = Icons.Rounded.RoundedCorner,
                            tag = "app-artwork-follow-icon-roundness-${app.packageName}",
                            custom = overrides.generatedArtworkFollowIconRoundness != null,
                            checked = effective.generatedArtworkFollowIconRoundness,
                            onChange = { save(overrides.copy(generatedArtworkFollowIconRoundness = it)) },
                        )
                    }
                }
            }
        }
        item(key = "app-artwork-cutout") {
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(bottom = 12.dp)) {
                val tag = "app-artwork-cutout-${app.packageName}"
                AppSwitchOverride(
                    title = words.artworkCutout,
                    summary = words.artworkCutoutSummary(cutout),
                    icon = Icons.Rounded.Tonality,
                    tag = tag,
                    custom = overrides.hasCutoutOverride,
                    checked = cutout != null,
                    valueLabel = when {
                        cutout != null -> words.cutoutValue(cutout, effective.artworkCutoutTransparency)
                        effective.artworkCutout -> words.solidFillInactive
                        else -> null
                    },
                    onChange = { enabled ->
                        // Switching sources never rewrites a saved effect. Pick a supported default
                        // only when the user explicitly customizes this icon.
                        val target = effective.artworkCutoutTarget.forSource(currentSource?.masks)
                            ?: ArtworkCutoutTarget.ICON_BACKGROUND
                        save(overrides.copy(
                            artworkCutout = enabled,
                            artworkCutoutTarget = target.takeIf { enabled != null },
                            artworkCutoutTransparency = effective.artworkCutoutTransparency.takeIf { enabled != null },
                        ))
                    },
                )
                ArtworkCutoutPicker(
                    visible = overrides.hasCutoutOverride && cutout != null,
                    selected = effective.artworkCutoutTarget, tag = tag,
                    allowSolidFill = currentSource?.masks?.supportsSolidFill == true,
                    transparency = effective.artworkCutoutTransparency,
                    onPreview = { cutoutDraft = it },
                    onTransparencyChange = { save(overrides.copy(artworkCutoutTransparency = it)) },
                    onSelect = { save(overrides.copy(artworkCutoutTarget = it)) },
                )
                SolidFillNotice(effective.activeCutout == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
            }
        }
        item(key = "app-reset") {
            AnimatedIconSettingsContent(visible = overrides.hasOverrides) {
                Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(bottom = 12.dp)) {
                    LiquidTextButton(
                        text = words.resetApp,
                        onClick = { dragging = null; save(AppIconOverrides()) },
                        modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("app-icon-reset-${app.packageName}"),
                    )
                }
            }
        }
        item(key = "app-restart-hint") {
            AnimatedIconSettingsContent(visible = restartHint) {
                Text(strings.restartHint, style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(bottom = 12.dp))
            }
        }
    }
}

@Composable
private fun AppSwitchOverride(
    title: String,
    summary: String,
    icon: ImageVector,
    tag: String,
    custom: Boolean,
    checked: Boolean,
    valueLabel: String? = null,
    onChange: (Boolean?) -> Unit,
) {
    val words = rememberIconPreferencesStrings()
    val value = valueLabel ?: if (checked) words.on else words.off
    LiquidDropdownPreference(
        title = title,
        summary = "${if (custom) words.custom else words.followDefault} ($value)",
        items = listOf(words.followDefault, words.custom),
        selectedIndex = if (custom) 1 else 0,
        startAction = { IconStylePreferenceIcon(icon) },
        modifier = Modifier.testTag("$tag-mode"),
        onSelectedIndexChange = { index -> onChange(if (index == 0) null else checked) },
    )
    AnimatedIconSettingsContent(visible = custom) {
        LiquidSwitchPreference(
            title = title,
            summary = summary,
            checked = checked,
            startAction = { IconStylePreferenceIcon(icon) },
            modifier = Modifier.testTag(tag),
            onCheckedChange = { onChange(it) },
        )
    }
}

@Composable
private fun AppArtworkPicker(
    app: LawniconsApp,
    selected: IconArtwork?,
    revision: Int,
    onSelect: (IconArtwork?) -> Unit,
) {
    val words = rememberIconPreferencesStrings()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var thumbnails by remember(context, configuration, app, revision) {
        mutableStateOf<Map<IconArtwork, Bitmap?>>(emptyMap())
    }
    LaunchedEffect(context, configuration, app, revision) {
        thumbnails = LawniconsAppsRepository.loadArtworkThumbnails(context, app)
    }
    val tag = "app-icon-artwork-${app.packageName}"
    Card(Modifier.padding(horizontal = PageSpacing.gutter).padding(bottom = 12.dp).selectableGroup()) {
        LiquidRadioPreference(
            title = words.automaticArtwork,
            summary = words.automaticArtworkHint,
            selected = selected == null,
            onClick = { onSelect(null) },
            modifier = Modifier.testTag("$tag-auto"),
        )
        for (option in IconArtwork.entries) {
            val system = option == IconArtwork.HYPER_OS
            val missing = system && !app.hasHyperOsArtwork
            if (missing && selected != option) continue
            val bitmap = thumbnails[option]
            LiquidRadioPreference(
                title = if (system) words.hyperOsArtwork else words.apkArtwork,
                summary = if (missing) words.artworkUnavailable else null,
                selected = selected == option,
                onClick = { onSelect(option) },
                modifier = Modifier.testTag("$tag-${option.id}"),
                startAction = {
                    val modifier = Modifier.padding(end = 12.dp).size(40.dp).clip(RoundedCornerShape(10.dp))
                    if (bitmap == null) Spacer(modifier)
                    else Image(bitmap.asImageBitmap(), null, modifier)
                },
            )
        }
    }
}
