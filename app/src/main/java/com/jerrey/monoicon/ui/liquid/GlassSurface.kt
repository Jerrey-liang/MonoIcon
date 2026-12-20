package com.jerrey.monoicon.ui.liquid

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalBarBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Sample the page behind the toolbar, keeping the glyph and its press feedback sharp. */
@Composable
internal fun LiquidBarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    holdDownState: Boolean = false,
    content: @Composable () -> Unit,
) {
    val surface = MiuixTheme.colorScheme.surfaceContainer
    IconButton(
        onClick = onClick,
        modifier = modifier.glassSurface(LocalBarBackdrop.current, CircleShape, surface, toolbar = true),
        enabled = enabled,
        holdDownState = holdDownState,
        content = content,
    )
}

internal fun Modifier.glassSurface(
    backdrop: Backdrop?,
    shape: Shape,
    surface: Color,
    toolbar: Boolean = false,
): Modifier {
    val dark = surface.luminance() < 0.5f
    val edge = Brush.linearGradient(
        0f to Color.White.copy(if (dark) 0.46f else 0.95f),
        0.38f to Color.White.copy(0.08f),
        0.7f to Color.Black.copy(0.06f),
        1f to Color.White.copy(0.54f),
    )
    val frame = dropShadow(
        shape,
        Shadow(radius = 5.dp, offset = DpOffset(0.dp, 2.dp), color = Color.Black.copy(if (dark) 0.22f else 0.09f)),
    ).border(1.dp, edge, shape)
    if (backdrop == null) return frame.background(surface, shape)
    val sheen = Brush.linearGradient(
        0f to Color.White.copy(if (dark) 0.22f else 0.48f),
        0.48f to Color.White.copy(0.02f),
        0.75f to Color.Transparent,
        1f to Color.White.copy(0.18f),
    )
    return frame.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            blur(if (toolbar) 6.dp.toPx() else 2.dp.toPx())
            lens(10.dp.toPx(), 9.dp.toPx(), depthEffect = true)
        },
        onDrawSurface = {
            // Page text may pass behind the toolbar. The logo samples only its own artwork.
            drawRect(surface, alpha = if (toolbar) 0.7f else 0.33f)
            drawRect(sheen)
        },
    )
}
