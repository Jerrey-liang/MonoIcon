package com.jerrey.monoicon.ui.liquid

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The solid fill gives way to a clear lens as in FlClash's LensGlass. Only the
 * sibling track is sampled. Resting and reduced-transparency thumbs need no shader.
 */
@Composable
internal fun LiquidThumb(
    track: Backdrop?,
    lift: Float,
    fill: Color,
    modifier: Modifier = Modifier,
) {
    if (track == null || lift <= 0f) {
        Spacer(modifier.background(fill, CircleShape))
        return
    }
    val surface = MiuixTheme.colorScheme.surfaceContainer
    val dark = surface.luminance() < 0.5f
    val rim = Brush.linearGradient(
        0f to Color.White.copy(alpha = (if (dark) 0.5f else 0.88f) * lift),
        0.42f to Color.White.copy(alpha = 0.11f * lift),
        0.58f to Color.Black.copy(alpha = 0.12f * lift),
        1f to Color.White.copy(alpha = 0.64f * lift),
    )
    Spacer(
        modifier
            .dropShadow(
                CircleShape,
                Shadow(
                    radius = 6.dp,
                    offset = DpOffset(0.dp, 2.dp),
                    color = Color.Black.copy(alpha = 0.2f * lift),
                ),
            )
            .border(1.1.dp, rim, CircleShape)
            .drawBackdrop(
                backdrop = track,
                shape = { CircleShape },
                effects = {
                    raisedLens(lift)
                },
                onDrawBackdrop = { drawTrack ->
                    // The lens extends beyond the track at both ends.
                    drawRect(surface, topLeft = -center, size = size * 2f)
                    drawTrack()
                },
                onDrawSurface = {
                    drawRect(fill, alpha = 1f - lift)
                    drawRect(Color.White, alpha = (if (dark) 0.08f else 0.035f) * lift)
                },
            ),
    )
}
