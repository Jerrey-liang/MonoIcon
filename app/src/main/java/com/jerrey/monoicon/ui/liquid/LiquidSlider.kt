package com.jerrey.monoicon.ui.liquid

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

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
    val track = rememberLayerBackdrop()
    var pressed by remember { mutableStateOf(false) }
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
        thumb = { state -> LiquidThumb(track, active = pressed || state.isDragging) },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(32.dp).layerBackdrop(track)) {
                val fraction = state.coercedValueAsFraction
                val thickness = 6.dp.toPx()
                val start = Offset(0f, center.y)
                val end = Offset(size.width, center.y)
                scale(scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, scaleY = 1f) {
                    drawLine(colors.sliderBackground, start, end, thickness, StrokeCap.Round)
                    if (fraction > 0f) {
                        drawLine(colors.primary, start, Offset(size.width * fraction, center.y), thickness, StrokeCap.Round)
                    }
                    keyPoints.forEach { key ->
                        val position = (key - valueRange.start) / span
                        drawCircle(
                            color = if (position <= fraction) colors.sliderKeyPointForeground else colors.sliderKeyPoint,
                            radius = 1.7.dp.toPx(),
                            center = Offset(size.width * position, center.y),
                        )
                    }
                }
            }
        },
    )
}
