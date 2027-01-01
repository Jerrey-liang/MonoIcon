package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.popup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.Check
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Anchor to the enclosing Box, which may be a preference row or a single icon. */
@Composable
internal fun LiquidOptionsPopup(
    show: Boolean,
    motion: MenuMotion,
    items: List<String>,
    selectedIndex: Int = -1,
    onSelectedIndexChange: (Int) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var anchor by remember { mutableStateOf(Rect.Zero) }
    if (items.isNotEmpty()) {
        Spacer(Modifier.size(0.dp).onGloballyPositioned {
            anchor = it.parentLayoutCoordinates?.boundsInWindow() ?: Rect.Zero
        })
    }
    val expanded = show && items.isNotEmpty() && !anchor.isEmpty
    if (!expanded && !motion.visible) return
    val reduced = LocalLiquidAccessibility.current.reduceMotion
    var menuOrigin by remember { mutableStateOf<MenuOrigin?>(null) }
    val measured = menuOrigin != null
    LaunchedEffect(motion, expanded, reduced, measured) {
        // Leave the button in place until the host knows where to paint the glass.
        if (measured || !expanded || reduced) motion.animateTo(expanded, reduced)
    }
    if (!expanded && reduced) return
    // A selection can resize the trigger or even move its row. Keep the card
    // at its last position and let only the return destination follow the button.
    val panelAnchor = if (expanded) anchor else remember { anchor }
    LiquidOverlay(expanded, onDismissRequest, dim = {
        0.08f * if (reduced) 1f else motion.pose.progress.coerceIn(0f, 1f)
    }) { dismissOverlay ->
        var windowOrigin by remember { mutableStateOf(Offset.Zero) }
        val optical = !reduced && LocalLiquidBackdrop.current != null &&
            !LocalLiquidAccessibility.current.reduceTransparency && liquidOpticsAvailable()
        val origin = menuOrigin
        val density = LocalDensity.current.density
        val frames = remember(origin, reduced, density, motion) {
            derivedStateOf { if (reduced) null else origin?.frame(motion.pose, density) }
        }
        val scroll = rememberScrollState()
        val initialFocus = remember { FocusRequester() }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)).padding(16.dp)) {
            Layout(
                modifier = Modifier.fillMaxSize().onGloballyPositioned { windowOrigin = it.positionInWindow() },
                content = {
                    if (optical) MenuGlass(frames)
                    Column(
                        Modifier.widthIn(min = 168.dp, max = 320.dp).width(IntrinsicSize.Max)
                            .graphicsLayer {
                                val frame = frames.value
                                if (!reduced && !optical) alpha = frame?.glassAlpha ?: 0f
                                if (frame != null && origin != null) {
                                    scaleX = frame.size.width / origin.card.width.coerceAtLeast(1f)
                                    scaleY = frame.size.height / origin.card.height.coerceAtLeast(1f)
                                    translationX = frame.center.x
                                    translationY = frame.center.y
                                }
                            }
                            .then(if (optical) Modifier.clip(RoundedCornerShape(24.dp)) else
                                Modifier.liquidGlass(RoundedCornerShape(24.dp), profile = LiquidProfile.Menu))
                            .panelGestures()
                            .semantics {
                                popup()
                                isTraversalGroup = true
                                dismiss(action = dismissOverlay)
                            }
                            .then(if (selectedIndex >= 0) Modifier.selectableGroup() else Modifier)
                            .then(if (reduced) Modifier else Modifier.graphicsLayer {
                                val frame = frames.value
                                alpha = frame?.contentAlpha ?: 0f
                                val blur = frame?.blur ?: 0f
                                renderEffect = if (optical && blur > 0.1f) BlurEffect(blur, blur, TileMode.Decal) else null
                            })
                            .verticalScroll(scroll).padding(8.dp),
                    ) {
                        items.forEachIndexed { index, label ->
                            LiquidOptionRow(
                                label = label,
                                enabled = expanded,
                                choice = selectedIndex >= 0,
                                selected = index == selectedIndex,
                                modifier = if (index == selectedIndex.coerceIn(items.indices)) Modifier.focusRequester(initialFocus) else Modifier,
                                onClick = { if (dismissOverlay()) onSelectedIndexChange(index) },
                            )
                        }
                    }
                },
            ) { measurables, limits ->
                val width = limits.maxWidth
                val height = limits.maxHeight
                val local = panelAnchor.translate(-windowOrigin)
                val button = anchor.translate(-windowOrigin)
                val gap = 8.dp.roundToPx()
                val below = (height - local.bottom.roundToInt() - gap).coerceAtLeast(0)
                val above = (local.top.roundToInt() - gap).coerceAtLeast(0)
                val room = maxOf(below, above).coerceAtMost(height)
                // A split-screen window with a large anchor can otherwise leave a single clipped line.
                val maxHeight = if (room < 96.dp.roundToPx()) height else room
                val panel = measurables.last().measure(Constraints(maxWidth = width, maxHeight = maxHeight))
                val x = (if (layoutDirection == LayoutDirection.Ltr) local.right - panel.width else local.left)
                    .roundToInt().coerceIn(0, width - panel.width)
                val openBelow = panel.height <= below || below >= above
                val y = (if (openBelow) local.bottom.roundToInt() + gap else local.top.roundToInt() - gap - panel.height)
                    .coerceIn(0, height - panel.height)
                val offset = button.center - Offset(x + panel.width * 0.5f, y + panel.height * 0.5f)
                menuOrigin = MenuOrigin(Size(panel.width.toFloat(), panel.height.toFloat()), button.size, offset)
                val extraX = (abs(offset.x) + (button.width - panel.width) / 2f).coerceAtLeast(0f).roundToInt() + 16.dp.roundToPx()
                val extraY = (abs(offset.y) + (button.height - panel.height) / 2f).coerceAtLeast(0f).roundToInt() + 32.dp.roundToPx()
                val glass = if (optical) measurables.first().measure(
                    Constraints.fixed(panel.width + extraX * 2, panel.height + extraY * 2),
                ) else null
                layout(width, height) {
                    glass?.place(x - extraX, y - extraY)
                    panel.place(x, y)
                }
            }
        }
        LaunchedEffect(expanded) { if (expanded) initialFocus.requestFocus() }
    }
}

// Only the glass needs new shader geometry each frame. The rows keep their
// layout and read the same frame directly in their graphics layers.
@Composable
private fun MenuGlass(frames: State<MenuFrame?>) {
    val frame = frames.value
    Box(
        if (frame == null) Modifier else Modifier.graphicsLayer { alpha = frame.glassAlpha }
            .liquidGlass(RoundedCornerShape(0.dp), profile = LiquidProfile.Menu, menu = frame),
    )
}

@Composable
private fun LiquidOptionRow(
    label: String,
    enabled: Boolean,
    choice: Boolean,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val accessibility = LocalLiquidAccessibility.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(16.dp)
    val accent = if (accessibility.highContrast) colors.onSurface else colors.primary
    val fill = when {
        pressed -> colors.onSurface.copy(alpha = 0.14f)
        selected && accessibility.highContrast -> accent.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    val action = if (choice) {
        Modifier.selectable(selected, interaction, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
    } else {
        Modifier.clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
    }
    Row(
        modifier.fillMaxWidth().clip(shape).background(fill)
            .then(if (focused) Modifier.border(2.dp, colors.onSurface, shape) else Modifier)
            .then(action).heightIn(min = 48.dp).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.body1,
            color = colors.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
        if (choice) {
            // Keep the text column and popup width stable when the check moves.
            Box(Modifier.size(18.dp)) {
                if (selected) Icon(MiuixIcons.Basic.Check, null, Modifier.fillMaxSize(), tint = accent)
            }
        }
    }
}

@Composable
internal fun LiquidDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    summary: String? = null,
    actionSheet: Boolean = false,
    actions: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduced = LocalLiquidAccessibility.current.reduceMotion
    val progress = remember { Animatable(0f) }
    var scaleProgress by remember { mutableFloatStateOf(0f) }
    val visible by remember { derivedStateOf { progress.value != 0f } }
    if (!show && !visible) return
    LaunchedEffect(show, reduced) {
        val target = if (show) 1f else 0f
        if (reduced) {
            progress.snapTo(target)
            scaleProgress = target
        } else {
            progress.animateTo(target, spring(1f, 522f, 0.001f)) {
                // A centered alert fades out in place. Reopening mid-fade resumes
                // from that scale instead of jumping back to its entry size.
                if (show) scaleProgress = maxOf(scaleProgress, value.coerceIn(0f, 1f))
            }
            if (!show) scaleProgress = 0f
        }
    }
    if (!show && reduced) return
    LiquidOverlay(show, onDismissRequest, dim = {
        0.24f * if (reduced) 1f else progress.value.coerceIn(0f, 1f)
    }) { dismissOverlay ->
        val colors = MiuixTheme.colorScheme
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            val centered = !actionSheet || maxWidth >= 570.dp
            val compact = maxHeight < 240.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val bodyScroll = rememberScrollState()
            Column(
                Modifier.align(if (centered) Alignment.Center else Alignment.BottomCenter)
                    .widthIn(max = 456.dp).fillMaxWidth()
                    .liquidGlass(
                        RoundedCornerShape(32.dp),
                        profile = LiquidProfile.Alert,
                        motion = if (reduced) null else {
                            {
                                val amount = progress.value
                                alpha = amount.coerceIn(0f, 1f)
                                transformOrigin = TransformOrigin(0.5f, if (centered) 0.5f else 1f)
                                scaleX = if (centered) 1.2f - 0.2f * scaleProgress else 0.96f + 0.04f * amount
                                scaleY = scaleX
                                translationY = if (centered) 0f else 20.dp.toPx() * (1f - amount)
                            }
                        },
                        materialize = if (reduced) null else { { progress.value } },
                    )
                    .panelGestures()
                    .semantics {
                        dialog()
                        paneTitle = title
                        isTraversalGroup = true
                        dismiss(action = dismissOverlay)
                    }
                    .then(if (compact) Modifier.verticalScroll(bodyScroll) else Modifier)
                    .padding(20.dp),
            ) {
                CompositionLocalProvider(LocalInsideLiquidPanel provides true, LocalLiquidBackdrop provides null) {
                    Column(
                        Modifier.fillMaxWidth().then(if (compact) Modifier else Modifier.weight(1f, fill = false).verticalScroll(bodyScroll)),
                    ) {
                        Text(title, modifier = Modifier.semantics { heading() }, style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                        if (summary != null) Text(summary, modifier = Modifier.padding(top = 4.dp),
                            style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
                        Spacer(Modifier.height(16.dp))
                        content()
                    }
                    Spacer(Modifier.height(12.dp))
                    actions()
                }
            }
        }
    }
}

// Make the panel the pointer target even between controls. Children still receive their own gestures.
private fun Modifier.panelGestures(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent() }
}
