package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownArrowEndAction
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.Check
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
internal fun LiquidDropdownPreference(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val available = enabled && items.isNotEmpty()
    var expanded by remember(available) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val engaged = available && (expanded || pressed)
    val colors = MiuixTheme.colorScheme
    val track = rememberControlBackdrop(engaged, colors.surfaceContainer)
    val ink = if (available) colors.onSurfaceVariantActions else colors.disabledOnSecondaryVariant
    val open = { expanded = true }
    val close = { expanded = false }
    BasicComponent(
        title = title,
        summary = summary,
        enabled = available,
        startAction = startAction,
        modifier = modifier
            .clickable(
                enabled = available,
                role = Role.DropdownList,
                interactionSource = interaction,
                onClick = open,
            )
            .semantics {
                if (available) {
                    if (expanded) collapse { close(); true }
                    else expand { open(); true }
                }
            },
        endActions = {
            Box(contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier.matchParentSize().recordControlTrack(track)
                        .background(colors.onSurface.copy(alpha = if (engaged && track == null) 0.14f else 0.06f), CircleShape),
                )
                Row(
                    modifier = Modifier
                        .then(if (track != null) Modifier.liquidGlass(CircleShape, backdrop = track, engaged = true) else Modifier)
                        .then(if (available && focused) Modifier.border(2.dp, colors.onSurface, CircleShape) else Modifier)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = items.getOrNull(selectedIndex).orEmpty(),
                        style = MiuixTheme.textStyles.body2,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DropdownArrowEndAction(actionColor = ink)
                }
                LiquidOptionsPopup(
                    show = available && expanded,
                    items = items,
                    selectedIndex = selectedIndex,
                    onSelectedIndexChange = onSelectedIndexChange,
                    onDismissRequest = close,
                )
            }
        },
    )
}

@Composable
internal fun LiquidRadioPreference(
    title: String,
    summary: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val colors = MiuixTheme.colorScheme
    val track = rememberControlBackdrop(pressed, colors.surfaceContainer)
    BasicComponent(
        title = title,
        summary = summary,
        modifier = modifier.selectable(
            selected = selected,
            interactionSource = interaction,
            role = Role.RadioButton,
            onClick = onClick,
        ),
        endActions = {
            val accent = if (LocalLiquidAccessibility.current.highContrast) colors.onSurface else colors.primary
            Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                if (pressed) {
                    Box(Modifier.matchParentSize().recordControlTrack(track)
                        .background(colors.primary.copy(alpha = 0.16f), CircleShape))
                    if (track != null) {
                        Box(Modifier.matchParentSize().liquidGlass(CircleShape, backdrop = track, engaged = true))
                    }
                }
                if (selected) {
                    Box(Modifier.matchParentSize().background(colors.primary.copy(alpha = 0.12f), CircleShape))
                }
                Box(
                    Modifier.matchParentSize().border(
                        1.5.dp,
                        if (selected) accent else colors.onSurface.copy(alpha = 0.34f),
                        CircleShape,
                    ),
                )
                if (focused) {
                    Box(Modifier.matchParentSize().border(2.dp, colors.onSurface, CircleShape))
                }
                if (selected) Icon(
                    MiuixIcons.Basic.Check, null, Modifier.size(18.dp),
                    tint = accent,
                )
            }
        },
    )
}

@Composable
internal fun LiquidSegmentedPicker(
    tabs: List<String>,
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val colors = MiuixTheme.colorScheme
    val accessibility = LocalLiquidAccessibility.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val select by rememberUpdatedState(onTabSelected)
    val selected = selectedTabIndex.coerceIn(tabs.indices)
    val scroll = rememberScrollState()
    val track = rememberControlBackdrop(true, colors.surface)
    val interactions = remember(tabs.size) { List(tabs.size) { MutableInteractionSource() } }
    val selectedPressed by interactions[selected].collectIsPressedAsState()
    var drag by remember(tabs.size) { mutableFloatStateOf(Float.NaN) }
    val dragging = drag.isFinite()
    val indicator by animateFloatAsState(
        targetValue = if (dragging) drag else selected.toFloat(),
        animationSpec = if (dragging || accessibility.reduceMotion) snap() else spring(0.85f, 520f, 0.001f),
        label = "Selected segment",
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val inset = 3.dp
        val cellWidth = maxOf((maxWidth - inset * 2) / tabs.size, with(density) { 72.sp.toDp() })
        val width = cellWidth * tabs.size + inset * 2
        val overflow = width > maxWidth + 0.5.dp
        val cellPx = with(density) { cellWidth.toPx() }
        val windowPx = constraints.maxWidth
        LaunchedEffect(selected, cellPx, windowPx, overflow, accessibility.reduceMotion) {
            if (overflow) {
                val center = (with(density) { inset.toPx() } + (selected + 0.5f) * cellPx - windowPx / 2f).roundToInt()
                if (accessibility.reduceMotion) scroll.scrollTo(center) else scroll.animateScrollTo(center)
            }
        }
        Box(Modifier.fillMaxWidth().then(if (overflow) Modifier.horizontalScroll(scroll) else Modifier)) {
            Box(Modifier.width(width)) {
                Canvas(Modifier.matchParentSize().recordControlTrack(track)) {
                    val radius = size.height / 2f
                    drawRoundRect(colors.surfaceContainer, cornerRadius = CornerRadius(radius))
                    for (index in 1 until tabs.size) {
                        val x = inset.toPx() + index * cellPx
                        drawLine(colors.onSurface.copy(alpha = 0.17f), Offset(x, radius * 0.55f),
                            Offset(x, size.height - radius * 0.55f), 1.dp.toPx())
                    }
                }
                Box(Modifier.matchParentSize().padding(inset)) {
                    Box(
                        Modifier.offset {
                            val segment = indicator.coerceIn(0f, tabs.lastIndex.toFloat())
                            IntOffset((segment * cellPx).roundToInt(), 0)
                        }
                            .width(cellWidth).fillMaxHeight()
                            .liquidGlass(CircleShape, tint = colors.primary.copy(alpha = 0.14f),
                                backdrop = track, engaged = selectedPressed || dragging)
                            .then(if (accessibility.highContrast) Modifier.border(2.dp, colors.onSurface, CircleShape) else Modifier),
                    )
                }
                Row(
                    Modifier.padding(inset).selectableGroup()
                        .semantics { collectionInfo = CollectionInfo(1, tabs.size) }
                        .pointerInput(overflow, cellPx, tabs.size, rtl) {
                            if (overflow) return@pointerInput
                            fun segmentAt(x: Float): Float =
                                (((if (rtl) size.width - x else x) / cellPx) - 0.5f).coerceIn(0f, tabs.lastIndex.toFloat())
                            try {
                                detectHorizontalDragGestures(
                                    onDragStart = { drag = segmentAt(it.x) },
                                    onHorizontalDrag = { change, _ -> drag = segmentAt(change.position.x) },
                                    onDragCancel = { drag = Float.NaN },
                                    onDragEnd = {
                                        val position = drag.roundToInt()
                                        drag = Float.NaN
                                        select(position)
                                    },
                                )
                            } finally {
                                drag = Float.NaN
                            }
                        },
                ) {
                    tabs.forEachIndexed { index, label ->
                        val isSelected = selected == index
                        val interaction = interactions[index]
                        val pressed by interaction.collectIsPressedAsState()
                        val focused by interaction.collectIsFocusedAsState()
                        Box(
                            Modifier.width(cellWidth).heightIn(min = 48.dp)
                                .selectable(
                                    selected = isSelected,
                                    interactionSource = interaction,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { select(index) },
                                )
                                .semantics { collectionItemInfo = CollectionItemInfo(0, 1, index, 1) }
                                .then(when {
                                    focused -> Modifier.border(2.dp, colors.onSurface, CircleShape)
                                    pressed && !isSelected -> Modifier.background(colors.onSurface.copy(alpha = 0.08f), CircleShape)
                                    else -> Modifier
                                })
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, style = MiuixTheme.textStyles.body2, color = colors.onSurface,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
