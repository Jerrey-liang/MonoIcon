// Settings controls follow KernelSU's Miuix pages, GPL-3.0-or-later.
package com.jerrey.monoicon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import com.jerrey.monoicon.theme.wallpaper.WallpaperStatus
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.liquid.LiquidRadioPreference
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun WallpaperColorSourceScreen(
    onBack: () -> Unit,
    wallpaperSnapshot: WallpaperSnapshot? = null,
) {
    val strings = LocalStrings.current
    val labels = rememberWallpaperColorSourceStrings()
    val repositoryWallpaper by WallpaperSourceRepository.state.collectAsState()
    val wallpaper = wallpaperSnapshot ?: repositoryWallpaper
    val selectedMode by ConfigManager.wallpaperColorMode.collectAsState()
    val custom by ConfigManager.customIconColors.collectAsState()
    var engine by remember { mutableStateOf(IconColorEngineId.fromId(ConfigManager.getColorEngineIdFromUi())) }
    var variant by remember { mutableStateOf(ConfigManager.getVariantIdFromUi()) }
    ObserveIconStyleConfig {
        engine = IconColorEngineId.fromId(ConfigManager.getColorEngineIdFromUi())
        variant = ConfigManager.getVariantIdFromUi()
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    var initialTarget by rememberSaveable { mutableStateOf(IconColorSlot.SEED) }
    var session by rememberSaveable { mutableIntStateOf(0) }
    fun editColors(target: IconColorSlot = IconColorSlot.SEED) {
        initialTarget = target
        session++
        editing = true
    }
    var restartHint by rememberSaveable { mutableStateOf(false) }

    KernelLazyPage(
        title = labels.title,
        onBack = onBack,
        modifier = Modifier.testTag("wallpaper-color-source-page"),
        actions = { HomeTopBarActions() },
        pinnedContent = preview@{
            if (selectedMode == WallpaperColorMode.CUSTOM) {
                CustomColorPreview(custom, engine, variant, labels, onEdit = ::editColors)
                return@preview
            }
            Column(
                modifier = Modifier.padding(horizontal = PageSpacing.gutter, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = labels.wallpaperPreview,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                WallpaperPreviewCard(wallpaper.bitmap, "wallpaper-color-source-image") {
                    Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                        if (wallpaper.status == WallpaperStatus.LOADING && wallpaper.bitmap == null) {
                            Text(
                                text = labels.wallpaperPreviewLoading,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                WallpaperPreviewNote(wallpaper.status)
            }
        },
    ) {
        if (selectedMode != WallpaperColorMode.CUSTOM) item {
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)
                .padding(bottom = PageSpacing.betweenCards).testTag("wallpaper-seed-preview")) {
                BasicComponent(
                    title = labels.seedColors,
                    bottomAction = {
                        WallpaperSeedPreview(
                            colors = wallpaper.seedColors(selectedMode),
                            waiting = (selectedMode != WallpaperColorMode.ROOT_ONLY && !wallpaper.systemColorsResolved) ||
                                (wallpaper.usesRootColors(selectedMode) && wallpaper.rootColorLoading),
                            fallbackColor = wallpaper.seedColor(selectedMode),
                            labels = labels,
                        )
                    },
                )
            }
        }
        item {
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter).selectableGroup()) {
                WallpaperColorMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    LiquidRadioPreference(
                        title = labels.modeName(mode),
                        summary = labels.modeSummary(mode),
                        selected = isSelected,
                        onClick = {
                            if (mode == WallpaperColorMode.CUSTOM) {
                                editColors()
                            } else if (!isSelected) {
                                ConfigManager.setWallpaperColorMode(mode)
                                restartHint = true
                            }
                        },
                        modifier = Modifier.testTag("wallpaper-color-mode-${mode.id}"),
                    )
                }
            }
        }
        item {
            AnimatedIconSettingsContent(visible = restartHint) {
                Text(
                    text = strings.restartHint,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.padding(PageSpacing.gutter),
                )
            }
        }
    }
    // Start each edit with the saved colors, keeping the old draft through the exit animation.
    key(session) {
        CustomColorEditor(
            show = editing,
            initial = custom,
            initialTarget = initialTarget,
            engine = engine,
            variant = variant,
            labels = labels,
            onDismiss = { editing = false },
            onSave = { colors ->
                editing = false
                if (selectedMode != WallpaperColorMode.CUSTOM || colors != custom) {
                    ConfigManager.setCustomIconColors(colors)
                    restartHint = true
                }
            },
        )
    }
}

@Composable
private fun WallpaperSeedPreview(
    colors: List<Int>,
    waiting: Boolean,
    fallbackColor: Int,
    labels: WallpaperColorSourceStrings,
) {
    if (colors.isEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (waiting) labels.seedLoading else labels.seedUnavailable,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (!waiting) WallpaperSeedSwatch(fallbackColor, labels.defaultSeed)
        }
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            colors.forEach { WallpaperSeedSwatch(it) }
        }
    }
}

@Composable
internal fun WallpaperSeedSwatch(color: Int, label: String? = null) {
    val hex = colorHex(color)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(14.dp)
                .background(Color(color), CircleShape)
                .border(1.dp, MiuixTheme.colorScheme.outline, CircleShape),
        )
        Text(
            text = if (label == null) hex else "$label $hex",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

internal fun colorHex(color: Int) = "#" + (color and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
