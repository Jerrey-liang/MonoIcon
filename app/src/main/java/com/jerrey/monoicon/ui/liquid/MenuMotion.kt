package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp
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

private const val OpenMillis = 450
private const val CloseMillis = 500

private fun pulse(time: Float, peak: Float, power: Float): Float {
    val x = time / peak
    return x.pow(power) * exp(power * (1f - x))
}

// Retain the entire pose on reversal. The corner spring and the glass hand-off
// cannot be reconstructed from the main spring's position alone.
internal data class MenuPose(
    val progress: Float,
    val round: Float,
    val glassAlpha: Float,
    val contentAlpha: Float,
    val openingDip: Float = 0f,
    val closingDip: Float = 0f,
    val lift: Float = 0f,
    val blurBump: Float = 0f,
) {
    companion object {
        val Closed = MenuPose(0f, 1f, 0f, 0f)
        val Open = MenuPose(1f, 0f, 1f, 1f)
    }

    fun towards(opening: Boolean, fraction: Float): MenuPose {
        val target = if (opening) Open else Closed
        if (fraction <= 0f) return this
        if (fraction >= 1f) return target
        val time = fraction * (if (opening) OpenMillis else CloseMillis) / 1000f
        val settle = ((1f - fraction) * 5f).coerceIn(0f, 1f)
        val spring = if (opening) response(time, 400f, 0.754f) else response(time, 165f, 0.8f)
        val amount = 1f + (spring - 1f) * settle
        val p = amount.coerceIn(0f, 1f)
        val remaining = 1f - p
        val travel = abs(target.progress - progress).coerceAtMost(1f)
        val transfer = if (opening) time / 0.065f else (time - 0.235f) / 0.215f
        return MenuPose(
            progress = lerp(progress, target.progress, amount),
            round = if (opening) {
                round * (1f - response((time - 0.07f).coerceAtLeast(0f), 324f, 0.75f)) * settle
            } else lerp(round, 1f, p),
            glassAlpha = lerp(glassAlpha, target.glassAlpha, transfer.coerceIn(0f, 1f)),
            contentAlpha = if (opening) {
                lerp(contentAlpha, 1f, ((p - 0.25f) / 0.75f).coerceIn(0f, 1f))
            } else contentAlpha * remaining.pow(4),
            openingDip = openingDip * remaining + if (opening) travel * pulse(time, 0.098f, 3.3f) * settle else 0f,
            closingDip = closingDip * remaining + if (opening) 0f else travel * pulse(time, 0.072f, 2.4f) * settle,
            lift = lift * remaining + if (opening) 0f else travel * pulse(time, 0.176f, 4.9f) * settle,
            blurBump = blurBump * remaining + travel * pulse(time, 0.069f, 2.1f) * settle,
        )
    }
}

internal class MenuMotion {
    var pose by mutableStateOf(MenuPose.Closed)
        private set
    val visible by derivedStateOf { pose != MenuPose.Closed }

    suspend fun animateTo(opening: Boolean, reduced: Boolean) {
        val start = pose
        val target = if (opening) MenuPose.Open else MenuPose.Closed
        if (reduced || start == target) {
            pose = target
            return
        }
        val duration = if (opening) OpenMillis else CloseMillis
        animate(0f, 1f, animationSpec = tween(duration, easing = LinearEasing)) { fraction, _ ->
            pose = start.towards(opening, fraction)
        }
    }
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

internal fun MenuOrigin.frame(pose: MenuPose, density: Float): MenuFrame {
    val progress = pose.progress
    val p = progress.coerceIn(0f, 1f)
    val distance = abs(offset.y)
    val direction = -offset.y.sign
    val dip = (minOf(1f, distance / (30f * density)) * 23f * density + 0.124f * distance) * pose.openingDip +
        minOf(0.21f * distance, 22f * density) * pose.closingDip
    val lift = minOf(distance * 0.25f, 19f * density) * pose.lift
    val diameter = button.minDimension * 0.41f
    val scale = progress + (1f - progress) * diameter / card.width.coerceAtLeast(1f)
    val height = card.width + (card.height - card.width) * progress
    val size = Size(
        (card.width * scale + (button.width - button.minDimension) * (1f - p)).coerceAtLeast(1f),
        (height * scale + (button.height - button.minDimension) * (1f - p)).coerceAtLeast(1f),
    )
    val radius = (24f * density + card.width * 0.48f * pose.round) * scale
    val absorbed = ((p - 0.7f) / 0.3f).coerceIn(0f, 1f)
    val shrink = (1f - 0.75f * p) * (1f - absorbed)
    val merge = p * (1f - absorbed)
    return MenuFrame(
        offset * (1f - progress) + Offset(0f, direction * dip), size,
        radius.coerceIn(0f, size.minDimension * 0.5f),
        offset * (1f - p * 0.5f) * (1f - absorbed) - Offset(0f, direction * lift),
        button * shrink, 28f * density * merge, pose.glassAlpha,
        pose.contentAlpha, density * (4f * (1f - pose.contentAlpha) + 1.9f * pose.blurBump),
    )
}

/** Give the button's painted area to the glass without changing its anchor or click target. */
@Composable
internal fun Modifier.menuTrigger(motion: MenuMotion): Modifier {
    if (LocalLiquidAccessibility.current.reduceMotion) return this
    return graphicsLayer {
        val amount = motion.pose.glassAlpha
        alpha = 1f - amount
        scaleX = 1f - amount * 0.35f
        scaleY = scaleX
    }
}
