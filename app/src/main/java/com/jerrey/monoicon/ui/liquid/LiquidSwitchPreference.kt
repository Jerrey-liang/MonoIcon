package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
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
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val Inset = 2.dp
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
            onValueChange = toggle,
        ),
        endActions = {
            val pressed by interactions.collectIsPressedAsState()
            LiquidSwitch(checked, enabled, pressed, toggle)
        },
    )
}

@Composable
private fun LiquidSwitch(checked: Boolean, enabled: Boolean, pressed: Boolean, onChange: (Boolean) -> Unit) {
    // Compress just the sampled track so its edges stay visible through the lens.
    val track = rememberLayerBackdrop {
        scale(scaleX = 1f, scaleY = 0.62f) { this@rememberLayerBackdrop.drawContent() }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = MiuixTheme.colorScheme
    val off = colors.onSurface.copy(alpha = 0.21f)
    val on = colors.primary
    val change by rememberUpdatedState(onChange)
    var drag by remember(checked, enabled, rtl) { mutableStateOf<Float?>(null) }
    val fraction by animateFloatAsState(
        targetValue = drag ?: if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = if (drag == null) 650f else 3000f),
        label = "Switch position",
    )
    // Quick row taps may complete before the scrolling container emits a press.
    val moving by remember { derivedStateOf { fraction in 0.01f..0.99f } }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .size(ThumbWidth + Travel + Inset * 2, ThumbHeight + Inset * 2)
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
            Modifier.matchParentSize().layerBackdrop(track).drawWithCache {
                val radius = CornerRadius(size.height / 2)
                val shading = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.12f), Color.Transparent))
                onDrawBehind {
                    drawRoundRect(lerp(off, on, fraction), cornerRadius = radius)
                    drawRoundRect(shading, cornerRadius = radius)
                }
            },
        )
        LiquidThumb(
            track = track,
            active = pressed || drag != null || moving,
            modifier = Modifier.offset { IntOffset((Inset + Travel * fraction).roundToPx(), 0) },
        )
    }
}
