// Settings controls follow KernelSU's Miuix pages, GPL-3.0-or-later.
package com.jerrey.monoicon.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.theme.color.dynamic.CustomIconColors
import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import com.jerrey.monoicon.theme.color.dynamic.Material2025ColorEngine
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.liquid.LiquidArrowPreference
import com.jerrey.monoicon.ui.liquid.LiquidDialog
import com.jerrey.monoicon.ui.liquid.LiquidTextButton
import com.jerrey.monoicon.ui.liquid.elasticPress
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val DraftSaver = Saver<CustomIconColors, String>(
    save = { it.encode() },
    restore = { CustomIconColors.decode(it) },
)

internal enum class IconColorSlot {
    SEED, LIGHT_FOREGROUND, LIGHT_BACKGROUND, DARK_FOREGROUND, DARK_BACKGROUND;

    fun get(colors: CustomIconColors): Int? = when (this) {
        SEED -> colors.seed
        LIGHT_FOREGROUND -> colors.lightForeground
        LIGHT_BACKGROUND -> colors.lightBackground
        DARK_FOREGROUND -> colors.darkForeground
        DARK_BACKGROUND -> colors.darkBackground
    }

    fun set(colors: CustomIconColors, color: Int?): CustomIconColors = when (this) {
        SEED -> if (color == colors.seed) colors else CustomIconColors(seed = requireNotNull(color))
        LIGHT_FOREGROUND -> colors.copy(lightForeground = color)
        LIGHT_BACKGROUND -> colors.copy(lightBackground = color)
        DARK_FOREGROUND -> colors.copy(darkForeground = color)
        DARK_BACKGROUND -> colors.copy(darkBackground = color)
    }
}

@Composable
internal fun CustomColorPreview(
    colors: CustomIconColors,
    engine: IconColorEngineId,
    variant: String,
    labels: WallpaperColorSourceStrings,
    onEdit: (IconColorSlot) -> Unit,
) {
    Card(Modifier.padding(horizontal = PageSpacing.gutter, vertical = 12.dp)) {
        LiquidArrowPreference(
            title = labels.editColors,
            summary = "${labels.seed} ${colorHex(colors.seed)}",
            modifier = Modifier.testTag("edit-custom-colors"),
            startAction = {
                Box(Modifier.padding(end = 12.dp).size(24.dp).background(Color(colors.seed), CircleShape)
                    .border(1.dp, MiuixTheme.colorScheme.outline, CircleShape))
            },
            onClick = { onEdit(IconColorSlot.SEED) },
        )
        PaletteGrid(rememberPreviewColors(colors, engine, variant), labels,
            Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp), select = onEdit)
    }
}

@Composable
internal fun CustomColorEditor(
    show: Boolean,
    initial: CustomIconColors,
    initialTarget: IconColorSlot,
    engine: IconColorEngineId,
    variant: String,
    labels: WallpaperColorSourceStrings,
    onDismiss: () -> Unit,
    onSave: (CustomIconColors) -> Unit,
) {
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(initial) }
    var target by rememberSaveable { mutableStateOf(initialTarget) }
    var reset by remember { mutableIntStateOf(0) }
    val strings = LocalStrings.current
    val engineName = when (engine) {
        IconColorEngineId.MATERIAL_2025 -> strings.colorEngine2025
        IconColorEngineId.MATERIAL_3 -> strings.colorEngineMaterial3
        IconColorEngineId.ANDROID_WALLPAPER -> strings.colorEngineAndroidWallpaper
    }
    val variantName = strings.colorVariants[Material2025ColorEngine.VariantId.fromId(variant).ordinal]
    LiquidDialog(
        show = show,
        onDismissRequest = onDismiss,
        title = labels.editColors,
        summary = "$engineName\n$variantName",
        actions = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidTextButton(labels.cancel, onDismiss, Modifier.weight(1f))
                LiquidTextButton(labels.save, { onSave(draft) }, Modifier.weight(1f), primary = true)
            }
        },
    ) {
        val preview = rememberPreviewColors(draft, engine, variant)
        PaletteGrid(preview, labels, target = target, select = { target = it })
        if (target == IconColorSlot.SEED) {
            Text(labels.seedHint, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        } else {
            LiquidTextButton(
                text = labels.resetColor,
                enabled = target.get(draft) != null,
                onClick = {
                    draft = target.set(draft, null)
                    reset++
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("reset-custom-color"),
            )
        }
        key(target, engine, variant, reset) {
            IconColorWheel(requireNotNull(target.get(preview)), labels) { draft = target.set(draft, it) }
        }
    }
}

@Composable
private fun rememberPreviewColors(
    colors: CustomIconColors,
    engine: IconColorEngineId,
    variant: String,
): CustomIconColors {
    // Only regenerate the two palettes when their inputs change, never while
    // dragging a foreground or background over the wheel.
    val generated = remember(colors.seed, variant, engine) {
        val seed = CustomIconColors(seed = colors.seed)
        val light = seed.resolve(false, variant, engine)
        val dark = seed.resolve(true, variant, engine)
        seed.copy(lightForeground = light.foreground, lightBackground = light.background,
            darkForeground = dark.foreground, darkBackground = dark.background)
    }
    return colors.copy(
        lightForeground = colors.lightForeground ?: generated.lightForeground,
        lightBackground = colors.lightBackground ?: generated.lightBackground,
        darkForeground = colors.darkForeground ?: generated.darkForeground,
        darkBackground = colors.darkBackground ?: generated.darkBackground,
    )
}

@Composable
private fun PaletteGrid(
    colors: CustomIconColors,
    labels: WallpaperColorSourceStrings,
    modifier: Modifier = Modifier,
    target: IconColorSlot? = null,
    select: (IconColorSlot) -> Unit,
) {
    fun color(swatch: IconColorSlot) = requireNotNull(swatch.get(colors))
    Column(modifier.then(if (target != null) Modifier.selectableGroup() else Modifier),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (target != null) {
            ColorSwatch(IconColorSlot.SEED, labels.seed, colors.seed, target, select)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (dark in listOf(false, true)) {
                val title = if (dark) labels.dark else labels.light
                val foreground = if (dark) IconColorSlot.DARK_FOREGROUND else IconColorSlot.LIGHT_FOREGROUND
                val background = if (dark) IconColorSlot.DARK_BACKGROUND else IconColorSlot.LIGHT_BACKGROUND
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Palette, null,
                            Modifier.size(36.dp).background(Color(color(background)), RoundedCornerShape(10.dp))
                                .padding(6.dp), tint = Color(color(foreground)))
                        Text(title, style = MiuixTheme.textStyles.body2)
                    }
                    ColorSwatch(foreground, labels.foreground, color(foreground), target, select, title)
                    ColorSwatch(background, labels.background, color(background), target, select, title)
                }
            }
        }
    }
}

@Composable
private fun ColorSwatch(
    slot: IconColorSlot,
    label: String,
    color: Int,
    target: IconColorSlot?,
    select: (IconColorSlot) -> Unit,
    scheme: String = "",
) {
    val colors = MiuixTheme.colorScheme
    val selected = target == slot
    val shape = RoundedCornerShape(18.dp)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val action = if (target == null) {
        Modifier.clickable(interactionSource = interaction, role = Role.Button) { select(slot) }
    } else {
        Modifier.selectable(selected, interactionSource = interaction, role = Role.RadioButton) { select(slot) }
    }
    val tag = if (target == null) "preview-custom" else "custom"
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("$tag-${slot.name.lowercase()}")
            .semantics(mergeDescendants = true) { contentDescription = "$scheme $label ${colorHex(color)}".trim() }
            .then(action)
            .elasticPress(interaction, enabled = true)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else colors.onSurface.copy(alpha = 0.06f), shape)
            .then(when {
                focused -> Modifier.border(2.dp, colors.onSurface, shape)
                selected -> Modifier.border(2.dp, colors.primary, shape)
                else -> Modifier
            })
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            Text(label, style = MiuixTheme.textStyles.footnote1, color = colors.onSurface)
            WallpaperSeedSwatch(color)
        }
    }
}
