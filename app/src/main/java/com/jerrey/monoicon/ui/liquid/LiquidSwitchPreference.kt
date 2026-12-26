package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val Travel = 20.dp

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
    var drag by remember(checked, enabled, rtl) { mutableStateOf<Float?>(null) }
    val destination = if (checked) 1f else 0f
    val immediate = drag != null || accessibility.reduceMotion || !enabled
    // The track's colour and the thumb's stretch follow time linearly. Only its centre overshoots.
    val fraction by animateFloatAsState(
        targetValue = drag ?: destination,
        animationSpec = if (immediate) snap() else tween(300, easing = LinearEasing),
        label = "Switch track",
    )
    val position by animateFloatAsState(
        targetValue = drag ?: destination,
        animationSpec = if (immediate) snap() else tween(300, easing = EaseOutBack),
        label = "Switch centre",
    )
    // A row tap, keyboard toggle or external change can happen without a press. A drag
    // that already crossed the midpoint should settle immediately instead of lifting twice.
    var crossing by remember { mutableStateOf(false) }
    LaunchedEffect(checked, enabled, accessibility.reduceMotion) {
        crossing = enabled && !accessibility.reduceMotion && abs(destination - fraction) > 0.5f
        if (crossing) {
            delay(200)
            crossing = false
        }
    }
    val held = enabled && (pressed || drag != null || crossing)
    val lift by animateFloatAsState(
        targetValue = if (held && !accessibility.reduceMotion) 1f else 0f,
        animationSpec = if (accessibility.reduceMotion || !enabled) snap() else tween(150, easing = EaseOutCubic),
        label = "Switch lift",
    )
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
            .pointerInput(enabled, checked, rtl) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragCancel = { drag = null },
                    onDragEnd = {
                        drag?.let { change(it >= 0.5f) }
                        drag = null
                    },
                ) { pointer, _ ->
                    val x = if (rtl) size.width - pointer.position.x else pointer.position.x
                    drag = ((x - size.width / 2f) / Travel.toPx() + 0.5f).coerceIn(0f, 1f)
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
