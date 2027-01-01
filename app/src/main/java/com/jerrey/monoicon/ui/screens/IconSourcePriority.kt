package com.jerrey.monoicon.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.ui.liquid.LiquidIconButton
import com.jerrey.monoicon.ui.liquid.LiquidOptionsPopup
import com.jerrey.monoicon.ui.liquid.MenuMotion
import com.jerrey.monoicon.ui.liquid.menuTrigger
import com.jerrey.monoicon.ui.liquid.LiquidSwitchPreference
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

/** Leave hidden sources in their saved slots in case a package update restores them. */
internal fun IconSourceChain.moveVisible(visibleOrder: List<IconSource>, from: Int, to: Int): IconSourceChain {
    val moved = visibleOrder.toMutableList()
    moved.add(to, moved.removeAt(from))
    val replacements = moved.iterator()
    return IconSourceChain(order.map { if (it in visibleOrder) replacements.next() else it }, enabled)
}

@Composable
internal fun IconSourcePriority(
    chain: IconSourceChain,
    tag: String,
    visibleOrder: List<IconSource> = chain.order,
    onChange: (IconSourceChain) -> Unit,
) {
    val words = rememberIconPreferencesStrings()
    val haptics = LocalHapticFeedback.current
    val rowHeights = remember(tag) { mutableMapOf<IconSource, Int>() }
    var drag by remember(tag, chain, visibleOrder) { mutableStateOf<SourceDrag?>(null) }
    if (visibleOrder.size == 1) {
        val source = visibleOrder.single()
        LiquidSwitchPreference(
            title = words.sourceName(source),
            modifier = Modifier.testTag("$tag-${source.id}-toggle"),
            checked = source in chain.enabled,
            onCheckedChange = { onChange(chain.withEnabled(source, it)) },
        )
        return
    }
    Column {
        visibleOrder.forEachIndexed { index, source ->
            key(source) {
                val sourceTag = "$tag-${source.id}"
                val moveTo by rememberUpdatedState<(Int) -> Unit> { target ->
                    if (target != index) onChange(chain.moveVisible(visibleOrder, index, target))
                }
                val active = drag
                val held = active?.takeIf { it.from == index }
                val shift = if (active != null && held == null) {
                    animateFloatAsState(active.neighborOffset(index), tween(150), label = "source position")
                } else null
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .onSizeChanged { rowHeights[source] = it.height }
                        .zIndex(if (held != null) 1f else 0f)
                        .graphicsLayer { translationY = held?.offset ?: shift?.value ?: 0f }
                        .then(if (held != null) Modifier.background(MiuixTheme.colorScheme.surfaceContainerHigh) else Modifier)
                        .testTag(sourceTag),
                ) {
                    SourcePositionHandle(
                        source = source,
                        index = index,
                        count = visibleOrder.size,
                        words = words,
                        tag = "$sourceTag-reorder",
                        onMoveTo = moveTo,
                        modifier = Modifier.pointerInput(chain, source, visibleOrder) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    if (drag == null) {
                                        drag = SourceDrag(index, visibleOrder.map { rowHeights[it] ?: size.height })
                                    }
                                },
                                onVerticalDrag = { _, delta ->
                                    drag?.takeIf { it.from == index }?.let {
                                        val previous = it.target
                                        it.moveBy(delta)
                                        if (it.target != previous) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    }
                                },
                                onDragEnd = {
                                    drag?.takeIf { it.from == index }?.let {
                                        drag = null
                                        moveTo(it.target)
                                    }
                                },
                                onDragCancel = { if (drag?.from == index) drag = null },
                            )
                        },
                    )
                    LiquidSwitchPreference(
                        title = words.sourceName(source),
                        insideMargin = PaddingValues(start = 6.dp, end = PageSpacing.cardStart, top = 4.dp, bottom = 4.dp),
                        modifier = Modifier.weight(1f).testTag("$sourceTag-toggle"),
                        checked = source in chain.enabled,
                        onCheckedChange = { onChange(chain.withEnabled(source, it)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcePositionHandle(
    source: IconSource,
    index: Int,
    count: Int,
    words: IconPreferencesStrings,
    tag: String,
    onMoveTo: (Int) -> Unit,
    modifier: Modifier,
) {
    var showPositions by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 4.dp)) {
        val menu = remember { MenuMotion() }
        LiquidIconButton(
            onClick = { showPositions = true },
            holdDownState = showPositions,
            modifier = modifier.size(48.dp).testTag(tag).menuTrigger(menu).semantics {
                contentDescription = words.reorderSource(source)
                stateDescription = words.sourcePosition(index + 1, count)
                customActions = buildList {
                    if (index > 0) add(CustomAccessibilityAction(words.moveSource(source, up = true)) {
                        onMoveTo(index - 1)
                        true
                    })
                    if (index < count - 1) add(CustomAccessibilityAction(words.moveSource(source, up = false)) {
                        onMoveTo(index + 1)
                        true
                    })
                }
            },
        ) {
            Icon(Icons.Rounded.Menu, contentDescription = null, tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        }
        LiquidOptionsPopup(
            show = showPositions,
            motion = menu,
            items = List(count) { words.positionOption(it + 1) },
            selectedIndex = index,
            onSelectedIndexChange = { position ->
                onMoveTo(position)
            },
            onDismissRequest = { showPositions = false },
        )
    }
}

/** Each stop is a possible new top edge, relative to where the dragged row started. */
private class SourceDrag(val from: Int, heights: List<Int>) {
    private val height = heights[from].toFloat()
    private val stops = FloatArray(heights.size).apply {
        for (i in from - 1 downTo 0) this[i] = this[i + 1] - heights[i]
        for (i in from + 1..lastIndex) this[i] = this[i - 1] + heights[i]
    }
    private var distance by mutableFloatStateOf(0f)
    val offset: Float get() = distance.coerceIn(stops.first(), stops.last())
    val target: Int by derivedStateOf { stops.indices.minBy { abs(stops[it] - offset) } }

    fun moveBy(delta: Float) {
        distance += delta
    }

    fun neighborOffset(index: Int): Float = when (index) {
        in from + 1..target -> -height
        in target until from -> height
        else -> 0f
    }
}
