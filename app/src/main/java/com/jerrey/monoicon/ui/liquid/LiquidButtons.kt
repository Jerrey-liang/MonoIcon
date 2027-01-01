package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

// Keep the click target and popup anchor at rest. Only the contents swell and
// follow the finger, including the solid buttons inside dialogs.
@Composable
internal fun Modifier.elasticPress(interaction: MutableInteractionSource, enabled: Boolean): Modifier {
    if (!enabled || LocalLiquidAccessibility.current.reduceMotion) return this
    val lift = remember(interaction) { Animatable(0f) }
    val response = remember { spring<Float>(0.593f, 311f, 0.001f) }
    var pull by remember(interaction) { mutableStateOf(Offset.Zero) }
    val translation = animateOffsetAsState(
        pull, if (pull == Offset.Zero) spring(0.593f, 311f) else spring(0.9f, 1024f),
        label = "Button pull",
    )
    LaunchedEffect(interaction) {
        var press: PressInteraction.Press? = null
        var release: Job? = null
        interaction.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> {
                    press = event
                    release?.cancel()
                    launch { lift.animateTo(1f, response) }
                }
                is PressInteraction.Release -> if (event.press === press) {
                    press = null
                    // Keep the original spring's velocity when a quick tap ends before it rises.
                    release = launch {
                        snapshotFlow { lift.value }.first { it >= 0.975f }
                        lift.animateTo(0f, response)
                    }
                }
                is PressInteraction.Cancel -> if (event.press === press) {
                    press = null
                    pull = Offset.Zero
                    release = launch { lift.animateTo(0f, response) }
                }
            }
        }
    }
    return pointerInput(interaction) {
        var origin = Offset.Zero
        inspectDragGestures(
            onDragStart = { origin = it.position },
            onDragEnd = { pull = Offset.Zero },
            onDragCancel = { pull = Offset.Zero },
        ) { change, _ ->
            val delta = change.position - origin
            val side = minOf(size.width, size.height).toFloat()
            pull = Offset(pressPull(delta.x, side), pressPull(delta.y, side))
        }
    }.graphicsLayer {
        val stretch = translation.value * lift.value.coerceIn(0f, 1f)
        val swell = 1f + lift.value * pressGrowth(size.maxDimension, 16.dp.toPx())
        translationX = stretch.x
        translationY = stretch.y
        scaleX = swell * (1f + 0.5f * abs(stretch.x) / size.width.coerceAtLeast(1f))
        scaleY = swell * (1f + 0.5f * abs(stretch.y) / size.height.coerceAtLeast(1f))
    }
}

@Composable
internal fun pressHighlight(engaged: Boolean, enabled: Boolean): Float {
    val target = if (enabled && engaged) 1f else 0f
    if (!enabled || LocalLiquidAccessibility.current.reduceMotion) return target
    return animateFloatAsState(
        targetValue = target,
        animationSpec = tween(if (engaged) 100 else 150),
        label = "Press highlight",
    ).value
}

@Composable
internal fun LiquidIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    holdDownState: Boolean = false,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MiuixTheme.colorScheme
    Box(
        modifier.defaultMinSize(48.dp, 48.dp)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button) {
                if (enabled) onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(42.dp).elasticPress(interaction, enabled), contentAlignment = Alignment.Center) {
            ButtonSurface(interaction, enabled, held = holdDownState)
            CompositionLocalProvider(LocalContentColor provides colors.onSurface.copy(alpha = if (enabled) 1f else 0.48f)) {
                content()
            }
        }
    }
}

@Composable
internal fun LiquidTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    variant: LiquidVariant = LiquidVariant.Regular,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MiuixTheme.colorScheme
    val foreground = when {
        variant == LiquidVariant.Clear -> Color.White
        primary && (LocalInsideLiquidPanel.current || LocalLiquidBackdrop.current == null) -> colors.onPrimary
        else -> colors.onSurface
    }
    val style = MiuixTheme.textStyles.body1
    val labelStyle = if (variant == LiquidVariant.Clear) with(LocalDensity.current) {
        style.copy(shadow = Shadow(Color.Black.copy(alpha = 0.94f), Offset(0f, 0.5.dp.toPx()), 1.2.dp.toPx()))
    } else style
    Box(
        modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button) {
                if (enabled) onClick()
            }.elasticPress(interaction, enabled),
        contentAlignment = Alignment.Center,
    ) {
        ButtonSurface(interaction, enabled, primary = primary, variant = variant)
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            style = labelStyle,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            color = foreground.copy(alpha = if (enabled) 1f else 0.48f),
        )
    }
}

@Composable
private fun BoxScope.ButtonSurface(
    interaction: MutableInteractionSource,
    enabled: Boolean,
    held: Boolean = false,
    primary: Boolean = false,
    variant: LiquidVariant = LiquidVariant.Regular,
) {
    val colors = MiuixTheme.colorScheme
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val accessibility = LocalLiquidAccessibility.current
    val engaged = enabled && (pressed || held)
    val panel = LocalInsideLiquidPanel.current
    val page = if (panel) null else LocalLiquidBackdrop.current
    val media = variant == LiquidVariant.Clear
    val fill = when {
        primary -> colors.primary
        panel -> colors.onSurface.copy(alpha = 0.09f)
        else -> colors.surfaceContainerHigh
    }
    val inline = page == null && !panel && !media && !primary
    val reveal = if (page == null && !media) pressHighlight(engaged, enabled) else 0f
    val track = rememberControlBackdrop(inline && (engaged || reveal > 0f), fill)
    if (page == null && !media) {
        Box(Modifier.matchParentSize().recordControlTrack(track).background(fill, CircleShape))
    }
    val drawsGlass = !panel && (page != null || track != null || media)
    if (drawsGlass) {
        Box(
            Modifier.matchParentSize()
                .then(if (inline) Modifier.graphicsLayer {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = reveal
                } else Modifier)
                .liquidGlass(
                    CircleShape,
                    profile = LiquidProfile.Button,
                    variant = variant,
                    interactive = enabled,
                    engaged = engaged,
                    tint = if (primary) colors.primary else Color.Unspecified,
                    backdrop = page ?: track,
                ),
        )
    }
    val ink = when {
        media -> Color.White
        primary && page == null -> colors.onPrimary
        else -> colors.onSurface
    }
    Box(
        Modifier.matchParentSize().clip(CircleShape)
            .then(if (reveal > 0f && !drawsGlass) Modifier.background(ink.copy(alpha = 0.10f * reveal), CircleShape) else Modifier)
            .then(when {
                focused && enabled -> Modifier.border(2.dp, ink, CircleShape)
                accessibility.highContrast -> Modifier.border(1.dp, ink.copy(alpha = 0.70f), CircleShape)
                else -> Modifier
            }),
    )
}
