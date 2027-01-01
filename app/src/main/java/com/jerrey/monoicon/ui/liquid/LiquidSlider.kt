package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/** Keep Compose's slider gestures, keyboard and range semantics underneath the glass. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String? = null,
    valueDescription: String? = null,
    keyPoints: List<Float> = emptyList(),
) {
    val colors = MiuixTheme.colorScheme
    val accessibility = LocalLiquidAccessibility.current
    val interaction = remember { MutableInteractionSource() }
    val dragging by interaction.collectIsDraggedAsState()
    var pressed by remember(enabled) { mutableStateOf(false) }
    val active = if (enabled && (pressed || dragging)) 1f else 0f
    val activation = if (accessibility.reduceMotion || !enabled || accessibility.highContrast) active else {
        val progress = remember { Animatable(0f) }
        LaunchedEffect(active) {
            // Reverse at the same speed even when the finger lifts halfway through the press.
            val remaining = abs(active - progress.value)
            if (remaining > 0f) {
                progress.animateTo(active, tween((100 * remaining).roundToInt(), easing = LinearEasing))
            }
        }
        progress.value
    }
    val track = rememberControlBackdrop(
        activation > 0f && !accessibility.highContrast && !accessibility.reduceMotion,
        colors.surfaceContainer,
    )
    val markerWidth = if (accessibility.highContrast) 4.dp else 4.dp - 2.dp * activation
    val feedback = LocalHapticFeedback.current
    val span = valueRange.endInclusive - valueRange.start
    val magnetThreshold = span * 0.01f
    val semanticsModifier = if (label != null || valueDescription != null) {
        Modifier.semantics {
            if (label != null) contentDescription = label
            if (valueDescription != null) stateDescription = valueDescription
        }
    } else Modifier
    Slider(
        value = value,
        interactionSource = interaction,
        valueRange = valueRange,
        enabled = enabled,
        modifier = modifier
            .then(semanticsModifier)
            .alpha(if (enabled) 1f else 0.45f)
            // Material 3 1.4 reports drags but no press interaction. Observe the
            // initial hold without consuming the slider's tap or scroll gestures.
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        pressed = false
                    }
                }
            },
        onValueChange = { target ->
            if (enabled) {
                val snap = keyPoints.firstOrNull { abs(it - target) < magnetThreshold }
                val next = snap ?: target
                if (next != value) {
                    when {
                        next == valueRange.start || next == valueRange.endInclusive ->
                            feedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        snap != null -> feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                }
                onValueChange(next)
            }
        },
        onValueChangeFinished = { if (enabled) onValueChangeFinished() },
        thumb = {
            // Keep the hit geometry fixed while the lens grows around the precise value marker.
            Box(Modifier.size(36.dp, 44.dp), contentAlignment = Alignment.Center) {
                if (track != null) {
                    LiquidThumb(
                        track = track,
                        lift = activation,
                        fill = Color.Transparent,
                        // A transparent thumb has no resting fill to mask its opaque backdrop.
                        modifier = Modifier.requiredSize(24.dp + 14.dp * activation).graphicsLayer {
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            alpha = activation
                        },
                    )
                }
                Spacer(Modifier.size(markerWidth, 44.dp).background(colors.primary, CircleShape))
            }
        },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(44.dp).recordControlTrack(track)) {
                val fraction = state.coercedValueAsFraction
                val x = size.width * fraction
                val gap = 6.dp.toPx() + markerWidth.toPx() / 2f
                val outer = CornerRadius(8.dp.toPx())
                val inner = CornerRadius(2.dp.toPx())
                fun segment(left: Float, right: Float, color: Color, start: CornerRadius, end: CornerRadius) {
                    if (right <= left) return
                    val bounds = RoundRect(
                        left, center.y - outer.y, right, center.y + outer.y,
                        start, end, end, start,
                    )
                    drawPath(Path().apply { addRoundRect(bounds) }, color)
                }
                scale(scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, scaleY = 1f) {
                    if (fraction > 0f) segment(-outer.x, x - gap, colors.primary, outer, inner)
                    if (fraction < 1f) segment(x + gap, size.width + outer.x, colors.sliderBackground, inner, outer)
                    keyPoints.forEach { key ->
                        if (span <= 0f || key !in valueRange) return@forEach
                        val position = (key - valueRange.start) / span
                        if (abs(size.width * position - x) < gap + 2.dp.toPx()) return@forEach
                        drawCircle(
                            color = if (position <= fraction) colors.sliderKeyPointForeground else colors.sliderKeyPoint,
                            radius = 2.dp.toPx(),
                            center = Offset(size.width * position, center.y),
                        )
                    }
                }
            }
        },
    )
}
