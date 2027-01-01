// Settings controls follow KernelSU's Miuix pages (GPL-3.0-or-later).
package com.jerrey.monoicon.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BorderOuter
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.ui.AppStrings
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.UiLanguage
import com.jerrey.monoicon.ui.liquid.LiquidSwitchPreference
import com.jerrey.monoicon.ui.uiLanguage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class IconStyleParameter(val tag: String) {
    ROUNDNESS("icon-roundness"), SIZE("icon-size"), BORDER("icon-border-size"), ARTWORK_ROUNDNESS("artwork-roundness");

    fun title(strings: AppStrings) = when (this) {
        ROUNDNESS -> strings.iconRoundness
        SIZE -> strings.iconSize
        BORDER -> strings.iconBorderSize
        ARTWORK_ROUNDNESS -> when (strings.uiLanguage) {
            UiLanguage.CHINESE -> "图案圆角"
            UiLanguage.JAPANESE -> "図柄の角丸"
            UiLanguage.ENGLISH -> "Artwork roundness"
        }
    }
}

/** The preview stays outside the scrolling controls, directly below the page title. */
@Composable
fun IconStyleParameterScreen(parameter: IconStyleParameter, onBack: () -> Unit) {
    val strings = LocalStrings.current
    val words = rememberIconPreferencesStrings()
    var defaults by remember { mutableStateOf(ConfigManager.getEffectiveIconStyleFromUi(null)) }
    var roundness by remember { mutableIntStateOf(defaults.roundnessPercent) }
    var size by remember { mutableIntStateOf(defaults.sizePercent) }
    var border by remember { mutableIntStateOf(defaults.borderPercent) }
    var artworkRoundness by remember { mutableIntStateOf(defaults.generatedArtworkRoundnessPercent) }
    var artworkFollowRoundness by remember { mutableStateOf(defaults.generatedArtworkFollowIconRoundness) }
    var mainlandSourceChain by remember { mutableStateOf(ConfigManager.getMainlandIconSourceChainFromUi()) }
    var gameSourceChain by remember { mutableStateOf(ConfigManager.getGameIconSourceChainFromUi()) }
    var colorEngine by remember { mutableStateOf(ConfigManager.getColorEngineIdFromUi()) }
    var variant by remember { mutableStateOf(ConfigManager.getVariantIdFromUi()) }
    var dragging by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var restartHint by rememberSaveable { mutableStateOf(false) }
    ObserveIconStyleConfig { key ->
        defaults = ConfigManager.getEffectiveIconStyleFromUi(null)
        if (!dragging || parameter != IconStyleParameter.ROUNDNESS) roundness = defaults.roundnessPercent
        if (!dragging || parameter != IconStyleParameter.SIZE) size = defaults.sizePercent
        if (!dragging || parameter != IconStyleParameter.BORDER) border = defaults.borderPercent
        if (!dragging || parameter != IconStyleParameter.ARTWORK_ROUNDNESS) artworkRoundness = defaults.generatedArtworkRoundnessPercent
        artworkFollowRoundness = defaults.generatedArtworkFollowIconRoundness
        mainlandSourceChain = ConfigManager.getMainlandIconSourceChainFromUi()
        gameSourceChain = ConfigManager.getGameIconSourceChainFromUi()
        colorEngine = ConfigManager.getColorEngineIdFromUi()
        variant = ConfigManager.getVariantIdFromUi()
        if (key == null) revision++
    }
    KernelLazyPage(
        title = parameter.title(strings),
        onBack = onBack,
        modifier = Modifier.testTag("${parameter.tag}-page"),
        actions = { HomeTopBarActions() },
        pinnedContent = {
            IconStylePreview(
                roundnessPercent = roundness,
                sizePercent = size,
                colorEngineId = colorEngine,
                variantId = variant,
                sourceChain = defaults.sourceChain,
                mainlandSourceChain = mainlandSourceChain,
                gameSourceChain = gameSourceChain,
                configRevision = revision,
                generatedIconBorderRatio = border / 100f,
                generatedArtworkRadiusFraction = if (artworkFollowRoundness) 0.25f + roundness / 400f else artworkRoundness / 200f,
                cutoutTarget = defaults.activeCutout,
                cutoutTransparency = defaults.artworkCutoutTransparency,
                generatedBorderOnly = parameter == IconStyleParameter.BORDER || parameter == IconStyleParameter.ARTWORK_ROUNDNESS,
                modifier = Modifier.padding(horizontal = PageSpacing.gutter).padding(top = 12.dp, bottom = 12.dp),
            )
        },
    ) {
        item {
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                IconStyleSlider(
                    title = parameter.title(strings),
                    summary = when (parameter) {
                        IconStyleParameter.ROUNDNESS -> strings.iconRoundnessSummary
                        IconStyleParameter.SIZE -> strings.iconSizeSummary
                        IconStyleParameter.BORDER -> strings.iconBorderSizeSummary
                        IconStyleParameter.ARTWORK_ROUNDNESS -> if (artworkFollowRoundness) words.artworkFollowingIcon else words.artworkRoundnessSummary
                    },
                    icon = when (parameter) {
                        IconStyleParameter.ROUNDNESS -> Icons.Rounded.RoundedCorner
                        IconStyleParameter.SIZE -> Icons.Rounded.AspectRatio
                        IconStyleParameter.BORDER -> Icons.Rounded.BorderOuter
                        IconStyleParameter.ARTWORK_ROUNDNESS -> Icons.Rounded.RoundedCorner
                    },
                    value = when (parameter) {
                        IconStyleParameter.ROUNDNESS -> roundness
                        IconStyleParameter.SIZE -> size
                        IconStyleParameter.BORDER -> border
                        IconStyleParameter.ARTWORK_ROUNDNESS -> artworkRoundness
                    },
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
                    tag = parameter.tag,
                    enabled = parameter != IconStyleParameter.ARTWORK_ROUNDNESS || !artworkFollowRoundness,
                    onValueChange = {
                        dragging = true
                        when (parameter) {
                            IconStyleParameter.ROUNDNESS -> roundness = it
                            IconStyleParameter.SIZE -> size = it
                            IconStyleParameter.BORDER -> border = it
                            IconStyleParameter.ARTWORK_ROUNDNESS -> artworkRoundness = it
                        }
                    },
                    onValueChangeFinished = {
                        dragging = false
                        when (parameter) {
                            IconStyleParameter.ROUNDNESS -> ConfigManager.setIconRoundnessPercent(roundness)
                            IconStyleParameter.SIZE -> ConfigManager.setIconSizePercent(size)
                            IconStyleParameter.BORDER -> ConfigManager.setGeneratedIconBorderRatio(border / 100f)
                            IconStyleParameter.ARTWORK_ROUNDNESS -> ConfigManager.setGeneratedArtworkRoundnessPercent(artworkRoundness)
                        }
                        restartHint = true
                    },
                )
                if (parameter == IconStyleParameter.ROUNDNESS) {
                    LiquidSwitchPreference(
                        title = words.artworkFollowIconRoundness,
                        summary = (if (artworkFollowRoundness) words.artworkFollowIconSummary else words.artworkIndependentSummary) + "\n${words.generatedBorderOnly}",
                        checked = artworkFollowRoundness,
                        startAction = { IconStylePreferenceIcon(Icons.Rounded.RoundedCorner) },
                        modifier = Modifier.testTag("artwork-follow-icon-roundness"),
                        onCheckedChange = {
                            artworkFollowRoundness = it
                            ConfigManager.setGeneratedArtworkFollowIconRoundness(it)
                            restartHint = true
                        },
                    )
                }
            }
        }
        item {
            AnimatedIconSettingsContent(visible = restartHint) {
                Text(strings.restartHint, style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.padding(PageSpacing.gutter))
            }
        }
    }
}
