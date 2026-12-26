// Settings controls and motion follow KernelSU's Miuix pages (GPL-3.0-or-later).
package com.jerrey.monoicon.ui.screens

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BorderOuter
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Style
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.color.dynamic.IconThemeColors
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.liquid.LiquidSwitchPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import com.jerrey.monoicon.ui.liquid.LiquidTextButton
import com.jerrey.monoicon.ui.liquid.LiquidDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private class AppDetailResources {
    var loaded: LawniconsApp? = null
}

/** An app's draft uses the same wallpaper, mask renderer and pinned host as global controls. */
@Composable
fun AppIconSettingsScreen(
    app: LawniconsApp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    loadExample: suspend (Context, LawniconsApp, IconSourceChain) -> List<IconStyleExample> =
        IconStylePreviewRepository::loadAppExample,
    renderExamples: (suspend (List<IconStyleExample>, IconThemeColors, Int, Int, Float) -> List<Bitmap>)? = null,
    loadAppResources: suspend (Context, LawniconsApp) -> LawniconsApp =
        LawniconsAppsRepository::loadAppResources,
) {
    val strings = LocalStrings.current
    val words = rememberIconPreferencesStrings()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var overrides by remember(app.packageName) { mutableStateOf(ConfigManager.getAppIconOverridesFromUi(app.packageName)) }
    var defaults by remember { mutableStateOf(ConfigManager.getEffectiveIconStyleFromUi(null)) }
    var colorEngine by remember { mutableStateOf(ConfigManager.getColorEngineIdFromUi()) }
    var variant by remember { mutableStateOf(ConfigManager.getVariantIdFromUi()) }
    var dragging by remember(app.packageName) { mutableStateOf<IconStyleParameter?>(null) }
    var revision by remember(app.packageName) { mutableIntStateOf(0) }
    var restartHint by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val effective = overrides.resolve(defaults)
    // A -> B -> A is a new load, even if A had previously supported a border.
    // Geometry changes retain the capability already confirmed by the real mask.
    val resources = remember(context, configuration, app, revision) { AppDetailResources() }
    var sourceResult by remember(resources, effective.sourceChain) {
        mutableStateOf<List<IconStyleExample>?>(null)
    }
    val currentSource = sourceResult?.firstOrNull()
    val borderSupported = currentSource?.generatedBorderSupported == true
    val inheritedPriority = overrides.sourceChain == null

    fun save(value: AppIconOverrides) {
        overrides = value.normalized()
        ConfigManager.setAppIconOverrides(app.packageName, overrides)
        restartHint = true
    }

    DisposableEffect(app.packageName, app.identity) {
        val listener: (String?) -> Unit = { key ->
            scope.launch {
                val saved = ConfigManager.getAppIconOverridesFromUi(app.packageName)
                // A default update must not replace a slider's unsaved drag position.
                overrides = when (dragging) {
                    IconStyleParameter.ROUNDNESS -> saved.copy(roundnessPercent = overrides.roundnessPercent)
                    IconStyleParameter.SIZE -> saved.copy(sizePercent = overrides.sizePercent)
                    IconStyleParameter.BORDER -> saved.copy(borderPercent = overrides.borderPercent)
                    IconStyleParameter.ARTWORK_ROUNDNESS -> saved.copy(generatedArtworkRoundnessPercent = overrides.generatedArtworkRoundnessPercent)
                    null -> saved
                }
                defaults = ConfigManager.getEffectiveIconStyleFromUi(null)
                colorEngine = ConfigManager.getColorEngineIdFromUi()
                variant = ConfigManager.getVariantIdFromUi()
                if (key == null) revision++
            }
        }
        ConfigManager.addOnConfigChangedListener(listener)
        onDispose { ConfigManager.removeOnConfigChangedListener(listener) }
    }
    DisposableEffect(context, activity, app.packageName) {
        val lifecycle = (activity as? LifecycleOwner)?.lifecycle
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false else revision++
            }
        }
        lifecycle?.addObserver(observer)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.data?.schemeSpecificPart == app.packageName) revision++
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
        onDispose {
            lifecycle?.removeObserver(observer)
            context.unregisterReceiver(receiver)
        }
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
                loadExamples = { context, chain ->
                    sourceResult = null
                    val refreshed = resources.loaded ?: try {
                        if (revision != 0) withContext(Dispatchers.Default) {
                            IconStylePreviewRepository.invalidateExamples()
                        }
                        loadAppResources(context, app).also {
                            currentCoroutineContext().ensureActive()
                            resources.loaded = it
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        app
                    }
                    currentCoroutineContext().ensureActive()
                    val examples = try {
                        loadExample(context, refreshed, chain)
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
                previewKey = app.identity,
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
            }
        }
        item(key = "app-source-priority") {
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(bottom = 12.dp)) {
                LiquidSwitchPreference(
                    title = words.inheritSourcePriority,
                    summary = if (inheritedPriority) words.inheritSourcePriorityHint
                        else words.sourcePrioritySummary(effective.sourceChain.enabled.isNotEmpty()),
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
                        val followCustom = overrides.generatedArtworkFollowIconRoundness != null
                        LiquidDropdownPreference(
                            title = words.artworkFollowIconRoundness,
                            summary = "${if (followCustom) words.custom else words.followDefault} (${if (effective.generatedArtworkFollowIconRoundness) words.on else words.off})",
                            items = listOf(words.followDefault, words.custom),
                            selectedIndex = if (followCustom) 1 else 0,
                            startAction = { IconStylePreferenceIcon(Icons.Rounded.RoundedCorner) },
                            modifier = Modifier.testTag("app-artwork-follow-icon-roundness-${app.packageName}-mode"),
                            onSelectedIndexChange = { index ->
                                save(overrides.copy(generatedArtworkFollowIconRoundness = if (index == 0) null else effective.generatedArtworkFollowIconRoundness))
                            },
                        )
                        AnimatedIconSettingsContent(visible = followCustom) {
                            LiquidSwitchPreference(
                                title = words.artworkFollowIconRoundness,
                                summary = if (effective.generatedArtworkFollowIconRoundness) words.artworkFollowIconSummary else words.artworkIndependentSummary,
                                checked = effective.generatedArtworkFollowIconRoundness,
                                startAction = { IconStylePreferenceIcon(Icons.Rounded.RoundedCorner) },
                                modifier = Modifier.testTag("app-artwork-follow-icon-roundness-${app.packageName}"),
                                onCheckedChange = { save(overrides.copy(generatedArtworkFollowIconRoundness = it)) },
                            )
                        }
                    }
                }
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
