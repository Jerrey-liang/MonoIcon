package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

private val shadowOutset = 12.dp
private val mediaSurface = Color(0xFF202124)
private val centerContact = Offset(0.5f, 0.5f)

/**
 * Glass for a floating control or panel. Regular protects theme-colored foregrounds. Clear lets
 * artwork pass at full resolution and supports light foregrounds. A null [backdrop] draws a
 * solid accessible surface. The source must be a sibling recording in the same window.
 *
 * [interactive] observes touch without consuming it. [engaged] also lets a parent that owns
 * a gesture (for example, a slider) drive this surface's spring and illumination.
 * [motion] can transform the surface while keeping the background sampling in screen space.
 * Its transform origin is relative to the visible surface, before accounting for the shadow.
 * [materialize] controls the optics as the glass appears or disappears.
 */
@Composable
internal fun Modifier.liquidGlass(
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    variant: LiquidVariant = LiquidVariant.Regular,
    interactive: Boolean = false,
    tint: Color = Color.Unspecified,
    backdrop: Backdrop? = LocalLiquidBackdrop.current,
    engaged: Boolean = false,
    motion: (GraphicsLayerScope.() -> Unit)? = null,
    materialize: (() -> Float)? = null,
    profile: LiquidProfile = LiquidProfile.Pill,
    menu: MenuFrame? = null,
): Modifier {
    val accessibility = LocalLiquidAccessibility.current
    val light = LocalLiquidLight.current
    val colors = MiuixTheme.colorScheme
    val card = colors.surfaceContainer
    val dark = card.luminance() < 0.18f
    val surface = when {
        variant == LiquidVariant.Clear -> mediaSurface
        dark -> lerp(card, Color.White, 0.07f)
        profile == LiquidProfile.Button -> Color(0xFFFDFDFD)
        profile == LiquidProfile.Pill -> Color(0xFFF4F4F4)
        else -> colors.surface
    }
    val ink = if (variant == LiquidVariant.Clear) Color.White else colors.onSurface
    val accent = if (tint.isSpecified) tint else Color.Transparent
    val optical = backdrop != null && !accessibility.reduceTransparency && liquidOpticsAvailable()
    val contrastRange = remember(ink, accessibility.highContrast) { ink.backgroundLuminance(accessibility.highContrast) }

    var pressed by remember(interactive) { mutableStateOf(false) }
    var contact by remember(interactive) { mutableStateOf(centerContact) }
    val input = if (interactive) Modifier.pointerInput(Unit) {
        try {
            inspectDragGestures(
                onDragStart = { down ->
                    contact = down.position.fractionOf(size)
                    pressed = true
                },
                onDragEnd = { pressed = false },
                onDragCancel = { pressed = false },
            ) { change, _ ->
                contact = change.position.fractionOf(size)
            }
        } finally {
            pressed = false
        }
    } else Modifier

    val target = if (engaged || pressed) 1f else 0f
    val response = if (accessibility.reduceMotion) rememberUpdatedState(target) else {
        animateFloatAsState(target, spring(0.593f, 311f, 0.001f), label = "Glass pressure")
    }
    val moving by remember(response) {
        derivedStateOf(structuralEqualityPolicy()) { response.value != 0f }
    }
    // Buttons move their label and fill together while their click bounds stay fixed.
    val deformsOnPress = profile != LiquidProfile.Button && !accessibility.reduceMotion && (interactive || engaged || moving)
    val transform: (GraphicsLayerScope.() -> Unit)? = if (motion != null || deformsOnPress) {
        {
            motion?.invoke(this)
            val margin = if (optical) shadowOutset.roundToPx().toFloat() else 0f
            val width = (size.width - margin * 2f).coerceAtLeast(1f)
            val height = (size.height - margin * 2f).coerceAtLeast(1f)
            if (margin > 0f && transformOrigin != TransformOrigin.Center) {
                transformOrigin = TransformOrigin(
                    (margin + width * transformOrigin.pivotFractionX) / size.width.coerceAtLeast(1f),
                    (margin + height * transformOrigin.pivotFractionY) / size.height.coerceAtLeast(1f),
                )
            }
            if (deformsOnPress) {
                val lift = minOf(width * 0.055f, height * 0.055f, 3.5.dp.toPx()) * response.value
                scaleX *= 1f + lift * (1.0f + abs(contact.x - 0.5f)) / width
                scaleY *= 1f + lift * (0.8f + abs(contact.y - 0.5f)) / height
            }
        }
    } else null

    if (!optical) {
        val base = if (variant == LiquidVariant.Clear) mediaSurface else card
        val backing = remember(base, accent) { lerp(base, accent.copy(alpha = 1f), accent.alpha * 0.21f) }
        val idle = remember(backing, contrastRange) { backing.protectForeground(contrastRange) }
        val active = remember(backing, contrastRange, ink) {
            lerp(backing, ink, 0.075f).protectForeground(contrastRange)
        }
        val edge = ink.copy(alpha = if (accessibility.highContrast) 0.64f else 0.20f)
        return this.then(input)
            .then(if (transform != null) Modifier.graphicsLayer(transform) else Modifier)
            .clip(shape)
            .border(if (accessibility.highContrast) 1.5.dp else 1.dp, edge, shape)
            .drawBehind { drawRect(lerp(idle, active, response.value.coerceIn(0f, 1f))) }
    }

    val diffusion = remember { LiquidDiffusion() }
    return this.then(input)
        // The shader draws an actual background-dependent shadow outside the silhouette. Expand
        // only the render layer, then give the child its original constraints and hit bounds.
        .layout { measurable, constraints ->
            val margin = shadowOutset.roundToPx()
            val layer = measurable.measure(constraints.offset(horizontal = margin * 2, vertical = margin * 2))
            layout(layer.width - margin * 2, layer.height - margin * 2) {
                layer.place(-margin, -margin)
            }
        }
        .drawBackdrop(
            backdrop = backdrop,
            shape = { RectangleShape },
            layerBlock = transform,
            effects = {
                liquidOptics(
                    glassShape = shape,
                    variant = variant,
                    profile = profile,
                    menu = menu,
                    optics = profile.optics(dark),
                    surface = surface,
                    ink = ink,
                    tint = accent,
                    contrastRange = contrastRange,
                    highContrast = accessibility.highContrast,
                    press = if (accessibility.reduceMotion) 0f else response.value.coerceIn(0f, 1f),
                    flatPress = if (accessibility.reduceMotion) response.value else 0f,
                    pointer = contact,
                    light = light.value,
                    appearance = materialize?.invoke()?.coerceIn(0f, 1f) ?: 1f,
                    shadowOutset = shadowOutset.roundToPx().toFloat(),
                    diffusion = diffusion,
                )
            },
        )
        .padding(shadowOutset)
        .clip(shape)
}

private fun Color.backgroundLuminance(highContrast: Boolean): ClosedFloatingPointRange<Float> {
    val ink = convert(ColorSpaces.Srgb).luminance()
    // Leave room for 8-bit channel rounding when the display quantizes the rendered glass.
    val ratio = if (highContrast) 7.1f else 4.6f
    return if (ink < 0.18f) {
        ((ink + 0.05f) * ratio - 0.05f).coerceAtMost(1f)..1f
    } else {
        0f..((ink + 0.05f) / ratio - 0.05f).coerceAtLeast(0f)
    }
}

private fun Color.protectForeground(range: ClosedFloatingPointRange<Float>): Color {
    val linear = convert(ColorSpaces.LinearSrgb)
    val brightness = linear.luminance()
    val target = brightness.coerceIn(range)
    if (target == brightness) return this

    val anchor = if (target > brightness) 1f else 0f
    val amount = (target - brightness) / (anchor - brightness)
    return Color(
        red = linear.red + (anchor - linear.red) * amount,
        green = linear.green + (anchor - linear.green) * amount,
        blue = linear.blue + (anchor - linear.blue) * amount,
        alpha = alpha,
        colorSpace = ColorSpaces.LinearSrgb,
    ).convert(colorSpace)
}

private fun Offset.fractionOf(size: IntSize) = Offset(
    (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
    (y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
)
