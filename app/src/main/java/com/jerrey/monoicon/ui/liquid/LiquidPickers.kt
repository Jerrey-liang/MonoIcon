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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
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
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.Check
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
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
    val accessibility = LocalLiquidAccessibility.current
    val menu = remember { MenuMotion() }
    val track = rememberControlBackdrop(available && !accessibility.highContrast, colors.surfaceContainer)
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
                indication = null,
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
                    Modifier.matchParentSize().menuTrigger(menu).recordControlTrack(track)
                        .background(colors.onSurface.copy(alpha = if (engaged) 0.14f else 0.08f), CircleShape),
                )
                Row(
                    modifier = Modifier
                        .menuTrigger(menu)
                        .elasticPress(interaction, available)
                        .then(if (track != null) Modifier.liquidGlass(
                            CircleShape, backdrop = track, engaged = engaged, profile = LiquidProfile.Button,
                        ) else Modifier)
                        .then(when {
                            available && focused -> Modifier.border(2.dp, colors.onSurface, CircleShape)
                            accessibility.highContrast -> Modifier.border(1.dp, ink, CircleShape)
                            else -> Modifier
                        })
                        .heightIn(min = 32.dp).padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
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
                    Icon(
                        MiuixIcons.Regular.ExpandMore, null,
                        Modifier.size(18.dp).graphicsLayer {
                            rotationZ = 180f * if (accessibility.reduceMotion) {
                                if (expanded) 1f else 0f
                            } else menu.pose.progress
                        },
                        tint = ink,
                    )
                }
                LiquidOptionsPopup(
                    show = available && expanded,
                    motion = menu,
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
    summary: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    startAction: @Composable (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val colors = MiuixTheme.colorScheme
    val track = rememberControlBackdrop(pressed, colors.surfaceContainer)
    val checkScale by animateFloatAsState(
        if (selected) 1f else 0f,
        if (LocalLiquidAccessibility.current.reduceMotion) snap() else spring(0.72f, 520f),
        label = "Selection badge",
    )
    BasicComponent(
        title = title,
        summary = summary,
        startAction = startAction,
        modifier = modifier.selectable(
            selected = selected,
            interactionSource = interaction,
            role = Role.RadioButton,
            onClick = onClick,
        ),
        endActions = {
            val accent = if (LocalLiquidAccessibility.current.highContrast) colors.onSurface else colors.primary
            Box(Modifier.size(26.dp).elasticPress(interaction, enabled = true), contentAlignment = Alignment.Center) {
                if (pressed) {
                    Box(Modifier.matchParentSize().recordControlTrack(track)
                        .background(colors.primary.copy(alpha = 0.16f), CircleShape))
                    if (track != null) {
                        Box(Modifier.matchParentSize().liquidGlass(
                            CircleShape, backdrop = track, engaged = true, profile = LiquidProfile.Button,
                        ))
                    }
                }
                if (checkScale < 1f) {
                    Box(Modifier.size(22.dp).border(1.5.dp, colors.onSurface.copy(alpha = 0.34f), CircleShape))
                }
                if (checkScale > 0f) {
                    Box(
                        Modifier.size(22.dp).graphicsLayer { scaleX = checkScale; scaleY = checkScale }
                            .background(accent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MiuixIcons.Basic.Check, null, Modifier.size(16.dp),
                            tint = if (LocalLiquidAccessibility.current.highContrast) colors.surface else colors.onPrimary)
                    }
                }
                if (focused) {
                    Box(Modifier.matchParentSize().border(2.dp, colors.onSurface, CircleShape))
                }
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
    adaptLabels: Boolean = false,
) {
    if (tabs.isEmpty()) return
    val colors = MiuixTheme.colorScheme
    val accessibility = LocalLiquidAccessibility.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val select by rememberUpdatedState(onTabSelected)
    val selected = selectedTabIndex.coerceIn(tabs.indices)
    val scroll = rememberScrollState()
    val interactions = remember(tabs.size) { List(tabs.size) { MutableInteractionSource() } }
    val selectedPressed by interactions[selected].collectIsPressedAsState()
    var drag by remember(tabs.size) { mutableFloatStateOf(Float.NaN) }
    val dragging = drag.isFinite()
    val goal = if (dragging) drag else selected.toFloat()
    val indicator = animateFloatAsState(
        goal, when {
            accessibility.reduceMotion -> snap()
            dragging -> spring(0.872f, 500f, 0.001f)
            else -> spring(0.85f, 240.25f, 0.001f)
        },
        label = "Selected segment",
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val inset = 4.dp
        // Scale the minimum with the label font, including Android's nonlinear
        // font scaling. Leave room for the longest word before enabling scroll.
        val minimumCell = with(density) {
            if (adaptLabels) 12.sp.toDp() * 5 + 12.dp else 72.sp.toDp()
        }
        val cellWidth = maxOf((maxWidth - inset * 2) / tabs.size, minimumCell)
        val width = cellWidth * tabs.size + inset * 2
        val overflow = width > maxWidth + 0.5.dp
        val cellPx = with(density) { cellWidth.toPx() }
        val cellDp = cellWidth.value
        // A long slide lifts the filled thumb into a lens. Short adjustments settle in place.
        val travelling by remember(indicator, selected, cellDp) {
            derivedStateOf { abs(indicator.value - selected) * cellDp > 32f }
        }
        val lifted = selectedPressed || dragging || travelling
        val lift by animateFloatAsState(
            if (lifted && !accessibility.reduceMotion) 1f else 0f,
            if (accessibility.reduceMotion) snap() else spring(0.98f, 600f, 0.001f),
            label = "Segment lift",
        )
        val track = rememberControlBackdrop(lift > 0f && !accessibility.highContrast, colors.surface)
        val stretch by animateFloatAsState(
            1f + (abs(goal - indicator.value) * cellDp * 0.0012f).coerceAtMost(0.18f) * lift,
            if (accessibility.reduceMotion) snap() else spring(0.3f, 162f, 0.002f),
            label = "Segment stretch",
        )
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
                }
                Box(Modifier.matchParentSize().padding(inset)) {
                    LiquidThumb(
                        track = track,
                        lift = lift.coerceIn(0f, 1f),
                        fill = colors.primary,
                        modifier = Modifier.offset {
                            val segment = indicator.value.coerceIn(0f, tabs.lastIndex.toFloat())
                            IntOffset((segment * cellPx).roundToInt(), 0)
                        }
                            .width(cellWidth).fillMaxHeight()
                            .graphicsLayer {
                                scaleX = (1f + 24.dp.toPx() * lift / size.width.coerceAtLeast(1f)) * stretch
                                scaleY = (1f + 16.dp.toPx() * lift / size.height.coerceAtLeast(1f)) / stretch
                            }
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
                    verticalAlignment = if (adaptLabels) Alignment.CenterVertically else Alignment.Top,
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
                            val underThumb by remember(indicator, index) {
                                derivedStateOf { abs(index - indicator.value) <= 0.5f }
                            }
                            val style = MiuixTheme.textStyles.body2
                            Text(label, style = style,
                                modifier = if (adaptLabels) Modifier.fillMaxWidth() else Modifier,
                                autoSize = if (adaptLabels) TextAutoSize.StepBased(
                                    minFontSize = 12.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp,
                                ) else null,
                                color = if (underThumb && (track == null || lift < 0.5f)) colors.onPrimary else colors.onSurface,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
