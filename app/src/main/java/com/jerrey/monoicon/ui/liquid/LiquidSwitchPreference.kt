package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private val Travel = 20.dp
private const val ToggleMillis = 300
private const val TapLiftMillis = 200

private class SwitchMotion(initial: Float, private var fromDrag: Boolean = false) {
    var fraction by mutableFloatStateOf(initial)
        private set
    var position by mutableFloatStateOf(initial)
        private set
    var crossing by mutableStateOf(false)
        private set

    suspend fun settle(target: Float) {
        val start = fraction
        val center = position
        val dragged = fromDrag
        fromDrag = false
        val distance = maxOf(abs(target - start), abs(target - center)).coerceAtMost(1f)
        val duration = (ToggleMillis * distance).roundToInt()
        if (duration == 0) {
            fraction = target
            position = target
            crossing = false
            return
        }
        // Drive the glass, stretch and colour from the same clock, including motion scaling.
        // A dragged thumb only travels the remaining distance, without a second bounce.
        val lift = !dragged && abs(target - start) > 0.5f
        crossing = lift
        animate(0f, 1f, animationSpec = tween(duration, easing = LinearEasing)) { t, _ ->
            fraction = start + (target - start) * t
            val along = if (dragged) t else EaseOutBack.transform(t)
            position = center + (target - center) * along
            crossing = lift && t * ToggleMillis < TapLiftMillis
        }
    }
}

@Composable
internal fun LiquidSwitchPreference(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    insideMargin: PaddingValues = BasicComponentDefaults.InsideMargin,
    enabled: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    val feedback = LocalHapticFeedback.current
    val toggle: (Boolean) -> Unit = { next ->
        if (enabled && next != checked) {
            feedback.performHapticFeedback(if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onCheckedChange(next)
        }
    }
    // One toggle target for the whole row. Only a horizontal drag belongs to the capsule.
    BasicComponent(
        title = title,
        summary = summary,
        startAction = startAction,
        insideMargin = insideMargin,
        enabled = enabled,
        modifier = modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = interactions,
            indication = null,
            onValueChange = toggle,
        ),
        endActions = {
            val pressed by interactions.collectIsPressedAsState()
            val focused by interactions.collectIsFocusedAsState()
            LiquidSwitch(checked, enabled, pressed, focused, toggle)
        },
    )
}

@Composable
private fun LiquidSwitch(
    checked: Boolean,
    enabled: Boolean,
    pressed: Boolean,
    focused: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val accessibility = LocalLiquidAccessibility.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = MiuixTheme.colorScheme
    val change by rememberUpdatedState(onChange)
    val destination = if (checked) 1f else 0f
    val animated = enabled && !accessibility.reduceMotion
    var motion by remember(animated, rtl) { mutableStateOf(SwitchMotion(destination)) }
    var drag by remember(checked, enabled, rtl, animated) { mutableStateOf<Float?>(null) }
    if (animated && drag == null) {
        LaunchedEffect(motion, checked) { motion.settle(destination) }
    }
    val fraction = drag ?: if (animated) motion.fraction else destination
    val position = drag ?: if (animated) motion.position else destination
    val held = pressed || drag != null || motion.crossing
    val lift = if (!animated) 0f else animateFloatAsState(
        targetValue = if (held) 1f else 0f,
        animationSpec = tween(150, easing = EaseOutCubic),
        label = "Switch lift",
    ).value
    val track = rememberControlBackdrop(lift > 0f && !accessibility.highContrast, colors.surfaceContainer)
    val stretch = if (accessibility.reduceMotion) 0f else sin(PI * fraction).toFloat()
    val diameter = 24.dp + 16.dp * lift
    val outline = when {
        enabled && focused -> Modifier.border(2.dp, colors.onSurface, CircleShape)
        accessibility.highContrast -> Modifier.border(1.dp, colors.onSurface, CircleShape)
        else -> Modifier
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(60.dp, 40.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .pointerInput(enabled, checked, rtl, animated) {
                if (!enabled) return@pointerInput
                fun finish(commit: Boolean) {
                    val end = drag ?: return
                    if (animated) motion = SwitchMotion(end, fromDrag = true)
                    drag = null
                    if (commit) change(end >= 0.5f)
                }
                try {
                    detectHorizontalDragGestures(
                        onDragCancel = { finish(false) },
                        onDragEnd = { finish(true) },
                    ) { _, delta ->
                        val start = drag ?: if (animated) motion.position else destination
                        val step = (if (rtl) -delta else delta) / Travel.toPx()
                        drag = (start.coerceIn(0f, 1f) + step).coerceIn(0f, 1f)
                    }
                } finally {
                    drag = null
                }
            },
    ) {
        Spacer(
            Modifier.size(52.dp, 32.dp)
                .recordControlTrack(track)
                .background(lerp(colors.onSurface.copy(alpha = 0.17f), colors.primary, fraction), CircleShape)
                .then(outline),
        )
        LiquidThumb(
            track = track,
            lift = lift,
            fill = lerp(colors.onSurfaceVariantActions, colors.onPrimary, fraction),
            modifier = Modifier.offset { IntOffset((Travel * (position - 0.5f)).roundToPx(), 0) }
                .size(diameter + 10.dp * stretch, diameter - 2.dp * stretch),
        )
    }
}
