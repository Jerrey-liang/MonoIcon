package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

// Prism UI's popup uses separate springs for the card, its corners and the return.
private fun response(time: Float, stiffness: Float, damping: Float): Float {
    val decay = sqrt(stiffness) * damping
    val frequency = sqrt(stiffness - decay * decay)
    return 1f - exp(-decay * time) * (cos(frequency * time) + decay / frequency * sin(frequency * time))
}

internal val menuOpen = Easing { response(it * 0.45f, 400f, 0.754f) }
internal val menuReturn = Easing {
    val settle = ((1f - it) * 5f).coerceIn(0f, 1f)
    1f + (response(it * 0.5f, 165f, 0.8f) - 1f) * settle
}

private fun pulse(time: Float, peak: Float, power: Float): Float {
    val x = time / peak
    return x.pow(power) * exp(power * (1f - x))
}

internal data class MenuOrigin(val card: Size, val button: Size, val offset: Offset)

// Coordinates are relative to the final menu centre, in physical pixels.
internal data class MenuFrame(
    val center: Offset,
    val size: Size,
    val radius: Float,
    val dropCenter: Offset,
    val dropSize: Size,
    val blend: Float,
    val glassAlpha: Float,
    val contentAlpha: Float,
    val blur: Float,
)

internal fun MenuOrigin.frame(progress: Float, elapsed: Float, opening: Boolean, density: Float): MenuFrame {
    val p = progress.coerceIn(0f, 1f)
    val distance = abs(offset.y)
    val direction = -offset.y.sign
    val dip = if (opening) {
        (minOf(1f, distance / (30f * density)) * 23f * density + 0.124f * distance) *
            pulse(elapsed, 0.098f, 3.3f)
    } else minOf(0.21f * distance, 22f * density) * pulse(elapsed, 0.072f, 2.4f)
    val lift = if (opening) 0f else minOf(distance * 0.25f, 19f * density) * pulse(elapsed, 0.176f, 4.9f)
    val diameter = button.minDimension * 0.41f
    val scale = progress + (1f - progress) * diameter / card.width.coerceAtLeast(1f)
    val height = card.width + (card.height - card.width) * progress
    val size = Size(
        (card.width * scale + (button.width - button.minDimension) * (1f - p)).coerceAtLeast(1f),
        (height * scale + (button.height - button.minDimension) * (1f - p)).coerceAtLeast(1f),
    )
    // Damp the last oscillation before handing the outline to the resting card.
    val settle = ((0.45f - elapsed) / 0.08f).coerceIn(0f, 1f)
    val round = if (opening) {
        (1f - response((elapsed - 0.07f).coerceAtLeast(0f), 324f, 0.75f)) * settle
    } else 1f - p
    val radius = (24f * density + card.width * 0.48f * round) * scale
    // Crossfade back to the real button while the droplet is still settling.
    val transfer = if (opening) elapsed / 0.065f else (0.45f - elapsed) / 0.215f
    val alpha = if (opening) ((p - 0.25f) / 0.75f).coerceIn(0f, 1f) else p.pow(4)
    val absorbed = ((p - 0.7f) / 0.3f).coerceIn(0f, 1f)
    val shrink = (1f - 0.75f * p) * (1f - absorbed)
    val merge = p * (1f - absorbed)
    return MenuFrame(
        offset * (1f - progress) + Offset(0f, direction * dip), size,
        radius.coerceIn(0f, size.minDimension * 0.5f),
        offset * (1f - p * 0.5f) * (1f - absorbed) - Offset(0f, direction * lift),
        button * shrink, 28f * density * merge, transfer.coerceIn(0f, 1f),
        alpha, density * (4f * (1f - alpha) + 1.9f * pulse(elapsed, 0.069f, 2.1f)),
    )
}

/** Give the button's painted area to the glass without changing its anchor or click target. */
@Composable
internal fun Modifier.menuTrigger(expanded: Boolean): Modifier {
    if (LocalLiquidAccessibility.current.reduceMotion) return this
    val amount = animateFloatAsState(
        if (expanded) 1f else 0f,
        if (expanded) tween(95) else tween(210, delayMillis = 235),
        label = "Menu trigger",
    )
    return graphicsLayer {
        alpha = 1f - amount.value
        scaleX = 1f - amount.value * 0.35f
        scaleY = scaleX
    }
}
